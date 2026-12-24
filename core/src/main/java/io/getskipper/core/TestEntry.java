package io.getskipper.core;

import java.time.Instant;

/**
 * A single test entry from the Google Spreadsheet.
 *
 * @param testId        the unique test identifier (normalized when used for lookups)
 * @param disabledUntil the date/time until which the test is disabled, or {@code null} if no date is set
 * @param notes         free-text notes column, ignored by Skipper
 * @param owner         optional column, empty when absent
 * @param issue         optional column (URL), empty when absent
 * @param reason        optional column, empty when absent
 */
public record TestEntry(
        String testId, Instant disabledUntil, String notes, String owner, String issue, String reason) {

    public TestEntry(String testId, Instant disabledUntil, String notes) {
        this(testId, disabledUntil, notes, "", "", "");
    }

    public TestEntry(String testId, Instant disabledUntil) {
        this(testId, disabledUntil, "");
    }
}
