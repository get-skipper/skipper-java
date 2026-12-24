package io.getskipper.core;

import com.google.api.client.http.HttpResponseException;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Retries Sheets reads on quota and transient server errors. Never use it for writes: repeating
 * an append or a row deletion could corrupt the sheet.
 */
final class SheetsRetry {

    private static final int ATTEMPTS = 4;
    private static final Set<Integer> STATUSES = Set.of(429, 500, 502, 503, 504);

    private SheetsRetry() {}

    interface Read<T> {
        T execute() throws IOException;
    }

    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    static <T> T read(Read<T> read) throws IOException {
        return read(read, Thread::sleep);
    }

    static <T> T read(Read<T> read, Sleeper sleeper) throws IOException {
        for (int retry = 0; ; retry++) {
            try {
                return read.execute();
            } catch (HttpResponseException e) {
                if (retry == ATTEMPTS - 1 || !STATUSES.contains(e.getStatusCode())) throw e;
                long delay = delayMillis(retry, e.getHeaders() == null ? null : e.getHeaders().getRetryAfter());
                SkipperLogger.logf("Sheets API returned %d; retry %d/%d in %dms",
                        e.getStatusCode(), retry + 1, ATTEMPTS - 1, delay);
                try {
                    sleeper.sleep(delay);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    /** Wait before retry number {@code retry} (from 0): Retry-After, else 0.5s, 1s, 2s plus jitter. */
    static long delayMillis(int retry, String retryAfter) {
        // shortcut: only the delta-seconds form of Retry-After; the date form falls back to backoff.
        if (retryAfter != null && retryAfter.matches("[1-9][0-9]{0,8}")) {
            return Math.min(Long.parseLong(retryAfter), 60) * 1000;
        }
        long base = 500L << retry;
        return base + ThreadLocalRandom.current().nextLong(base);
    }
}
