package io.getskipper.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds and emits the quarantine debt report at the end of every Skipper run.
 *
 * <p>The report is written to {@code GITHUB_STEP_SUMMARY} (appended) when that env var is set;
 * otherwise it is printed to stdout. A {@code skipper-report.json} artifact is always written
 * to the working directory.
 */
public final class SkipperReporter {

    private static final ObjectMapper MAPPER =
            new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private SkipperReporter() {}

    /**
     * Derives the quarantine report from the resolver's in-memory cache.
     *
     * <ul>
     *   <li><b>suppressedCount</b>: entries with {@code disabledUntil} in the future.</li>
     *   <li><b>expiringThisWeek</b>: suppressed entries expiring within 7 days.</li>
     *   <li><b>reenabledThisRun</b>: entries that have a past {@code disabledUntil} (expired).</li>
     *   <li><b>quarantineDaysDebt</b>: Σ (disabledUntil − today) in days for active suppressions.</li>
     * </ul>
     */
    public static QuarantineReport buildReport(SkipperResolver resolver) {
        Map<String, Instant> entries = resolver.getCacheEntries();
        Instant now = Instant.now();
        Instant weekFromNow = now.plus(7, ChronoUnit.DAYS);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        int suppressedCount = 0;
        long quarantineDaysDebt = 0;
        List<String> expiringThisWeek = new ArrayList<>();
        List<String> reenabledThisRun = new ArrayList<>();
        List<Map<String, String>> tests = new ArrayList<>();
        List<String> expiredToday = new ArrayList<>();
        List<String> stale = new ArrayList<>();
        int staleDays = QuarantinePolicy.staleDays();

        for (Map.Entry<String, Instant> e : entries.entrySet()) {
            Instant until = e.getValue();
            if (until == null) continue;

            if (until.isAfter(now)) {
                suppressedCount++;
                LocalDate expiryDate = until.atZone(ZoneOffset.UTC).toLocalDate();
                quarantineDaysDebt += ChronoUnit.DAYS.between(today, expiryDate);
                if (!until.isAfter(weekFromNow)) {
                    expiringThisWeek.add(e.getKey());
                }
                Map<String, String> test = new LinkedHashMap<>();
                test.put("testId", e.getKey());
                test.put("disabledUntil", expiryDate.minusDays(1).toString());
                test.putAll(resolver.getDetails(e.getKey()));
                tests.add(test);
            } else {
                reenabledThisRun.add(e.getKey());
                // Days since the test was enabled again, 0 on the first day.
                long age = ChronoUnit.DAYS.between(until.atZone(ZoneOffset.UTC).toLocalDate(), today);
                if (age == 0) expiredToday.add(e.getKey());
                if (staleDays > 0 && age > staleDays) stale.add(e.getKey());
            }
        }

        Collections.sort(expiringThisWeek);
        Collections.sort(reenabledThisRun);
        Collections.sort(expiredToday);
        Collections.sort(stale);
        tests.sort(java.util.Comparator.comparing(t -> t.get("testId")));
        String source = resolver.getSource() == null
                ? null
                : resolver.getSource().name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
        return new QuarantineReport(suppressedCount, expiringThisWeek, reenabledThisRun,
                quarantineDaysDebt, source, tests, expiredToday, stale);
    }

    /**
     * Emits the report as markdown (to {@code GITHUB_STEP_SUMMARY} or stdout) and writes
     * {@code skipper-report.json} in the current working directory.
     */
    public static void emitSummary(QuarantineReport report) throws IOException {
        String md = buildMarkdownSummary(report);
        String summaryFile = System.getenv("GITHUB_STEP_SUMMARY");
        if (summaryFile != null) {
            Files.writeString(Path.of(summaryFile), md, StandardOpenOption.APPEND);
        } else {
            System.out.println(md);
        }
        Files.writeString(Path.of("skipper-report.json"), toJson(report));
    }

    private static String buildMarkdownSummary(QuarantineReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append("## Skipper Quarantine Report\n\n");
        sb.append("| Metric | Value |\n");
        sb.append("|--------|-------|\n");
        sb.append("| Suppressed tests | ").append(report.suppressedCount()).append(" |\n");
        sb.append("| Expiring this week | ").append(report.expiringThisWeek().size()).append(" |\n");
        sb.append("| Re-enabled this run | ").append(report.reenabledThisRun().size()).append(" |\n");
        sb.append("| Quarantine-days debt | ").append(report.quarantineDaysDebt()).append(" |\n");

        if (report.source() != null) {
            sb.append('\n').append("api".equals(report.source()) ? "" : "⚠️ ")
                    .append("Skip list source: `").append(report.source()).append("`\n");
        }

        StringBuilder described = new StringBuilder();
        for (Map<String, String> t : report.tests()) {
            String extra = java.util.stream.Stream.of("owner", "reason", "issue")
                    .filter(t::containsKey)
                    .map(t::get)
                    .collect(java.util.stream.Collectors.joining(" · "));
            if (!extra.isEmpty()) {
                described.append("- `").append(t.get("testId")).append("` until ")
                        .append(t.get("disabledUntil")).append(" · ").append(extra).append('\n');
            }
        }
        if (described.length() > 0) {
            sb.append("\n### Quarantined\n\n").append(described);
        }

        if (!report.stale().isEmpty()) {
            sb.append("\n### Stale\n\n");
            for (String id : report.stale()) {
                sb.append("- `").append(id).append("`\n");
            }
        }

        if (!report.expiringThisWeek().isEmpty()) {
            sb.append("\n### Expiring this week\n\n");
            for (String id : report.expiringThisWeek()) {
                sb.append("- `").append(id).append("`\n");
            }
        }

        if (!report.reenabledThisRun().isEmpty()) {
            sb.append("\n### Re-enabled this run\n\n");
            for (String id : report.reenabledThisRun()) {
                sb.append("- `").append(id).append("`\n");
            }
        }

        return sb.toString();
    }

    private static String toJson(QuarantineReport report) throws IOException {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("suppressedCount", report.suppressedCount());
        map.put("expiringThisWeek", report.expiringThisWeek());
        map.put("reenabledThisRun", report.reenabledThisRun());
        map.put("quarantineDaysDebt", report.quarantineDaysDebt());
        map.put("source", report.source());
        map.put("tests", report.tests());
        map.put("expiredToday", report.expiredToday());
        map.put("stale", report.stale());
        return MAPPER.writeValueAsString(map);
    }
}
