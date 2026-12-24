package io.getskipper.core;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QuarantinePolicyTest {

    /** The instant a test disabled through today + days runs again. */
    private static Instant enabledAt(int days) {
        return Instant.now().truncatedTo(ChronoUnit.DAYS).plus(days + 1L, ChronoUnit.DAYS);
    }

    @Test
    void reportCarriesColumnsAndExpiredToday() {
        SkipperConfig config = SkipperConfig.builder("x", new io.getskipper.core.credentials.Base64Credentials("")).build();
        QuarantineReport report = SkipperReporter.buildReport(SkipperResolver.forTesting(config, List.of(
                new TestEntry("a", enabledAt(2), "", "ann", "", "flaky"),
                new TestEntry("today", enabledAt(-1)))));

        assertThat(report.tests()).singleElement().isEqualTo(Map.of(
                "testId", "a",
                "disabledUntil", enabledAt(2).minus(1, ChronoUnit.DAYS).toString().substring(0, 10),
                "owner", "ann",
                "reason", "flaky"));
        assertThat(report.expiredToday()).containsExactly("today");
        assertThat(report.source()).isNull();
    }

    @Test
    void maxQuarantineWarnsOrFails() {
        Map<String, Instant> entries = Map.of("ok", enabledAt(10), "long", enabledAt(11));
        QuarantinePolicy.checkMaxQuarantine(entries, 0, true);
        QuarantinePolicy.checkMaxQuarantine(entries, 10, false);
        QuarantinePolicy.checkMaxQuarantine(entries, 11, true);
        assertThatThrownBy(() -> QuarantinePolicy.checkMaxQuarantine(entries, 10, true))
                .isInstanceOf(QuarantineLimitException.class)
                .hasMessageEndingWith(": long");
    }

    @Test
    void optionalColumnsAreReadWhenPresent() {
        List<List<Object>> rows = List.of(List.of("testId", "owner"), List.of("a", " ann "), List.of("b"));
        List<TestEntry> entries =
                SheetsClient.parseEntries("s", rows, 0, -1, -1, new int[] {1, -1, -1});
        assertThat(entries).extracting(TestEntry::owner).containsExactly("ann", "");
        assertThat(entries).extracting(TestEntry::reason).containsOnly("");
    }
}
