package io.getskipper.core;

import java.util.List;
import java.util.Map;

/**
 * Snapshot of the quarantine state at the end of a test run.
 *
 * @param suppressedCount    number of tests currently suppressed (disabledUntil in the future)
 * @param expiringThisWeek   test IDs whose suppression expires within 7 days
 * @param reenabledThisRun   test IDs that were in the spreadsheet but whose suppression has expired
 * @param quarantineDaysDebt sum of (disabledUntil − today) in days across all active suppressions
 * @param source             {@code api}, {@code cache}, {@code fail-open}, or null when unknown
 * @param tests              suppressed tests: {@code testId}, {@code disabledUntil} (last disabled
 *                           day) and the optional {@code owner}, {@code issue}, {@code reason}
 * @param expiredToday       test IDs that run again from today
 * @param stale              test IDs expired more than {@code SKIPPER_STALE_DAYS} days ago
 */
public record QuarantineReport(
        int suppressedCount,
        List<String> expiringThisWeek,
        List<String> reenabledThisRun,
        long quarantineDaysDebt,
        String source,
        List<Map<String, String>> tests,
        List<String> expiredToday,
        List<String> stale) {

    public QuarantineReport(int suppressedCount, List<String> expiringThisWeek,
            List<String> reenabledThisRun, long quarantineDaysDebt) {
        this(suppressedCount, expiringThisWeek, reenabledThisRun, quarantineDaysDebt,
                null, List.of(), List.of(), List.of());
    }
}
