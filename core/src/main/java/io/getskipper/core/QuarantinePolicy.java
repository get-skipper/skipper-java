package io.getskipper.core;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/** {@code SKIPPER_STALE_DAYS} and {@code SKIPPER_MAX_QUARANTINE_DAYS}. */
final class QuarantinePolicy {

    private QuarantinePolicy() {}

    /** A positive whole number, or 0 when unset or invalid. */
    static int days(String name, String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        if (raw.matches("[1-9][0-9]{0,8}")) return Integer.parseInt(raw);
        SkipperLogger.warn(name + " must be a positive whole number; ignoring \"" + raw + "\".");
        return 0;
    }

    static int staleDays() {
        return days("SKIPPER_STALE_DAYS", System.getenv("SKIPPER_STALE_DAYS"));
    }

    static void checkMaxQuarantine(Map<String, Instant> entries) {
        checkMaxQuarantine(entries,
                days("SKIPPER_MAX_QUARANTINE_DAYS", System.getenv("SKIPPER_MAX_QUARANTINE_DAYS")),
                "true".equals(System.getenv("SKIPPER_MAX_QUARANTINE_FAIL")));
    }

    static void checkMaxQuarantine(Map<String, Instant> entries, int limit, boolean fail) {
        if (limit == 0) return;
        Instant today = Instant.now().truncatedTo(ChronoUnit.DAYS);
        // The stored instant is midnight after the last disabled day.
        List<String> tooLong = entries.entrySet().stream()
                .filter(e -> e.getValue() != null
                        && ChronoUnit.DAYS.between(today, e.getValue()) - 1 > limit)
                .map(Map.Entry::getKey)
                .sorted()
                .toList();
        if (tooLong.isEmpty()) return;
        String message = tooLong.size() + " test(s) disabled for more than " + limit
                + " days (SKIPPER_MAX_QUARANTINE_DAYS): " + String.join(", ", tooLong);
        if (fail) throw new QuarantineLimitException("[skipper] " + message);
        SkipperLogger.warn(message);
    }
}
