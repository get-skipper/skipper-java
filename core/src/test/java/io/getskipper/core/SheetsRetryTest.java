package io.getskipper.core;

import com.google.api.client.http.HttpHeaders;
import com.google.api.client.http.HttpResponseException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SheetsRetryTest {

    private static HttpResponseException error(int status, String retryAfter) {
        HttpHeaders headers = new HttpHeaders();
        if (retryAfter != null) headers.setRetryAfter(retryAfter);
        return new HttpResponseException.Builder(status, "error", headers).build();
    }

    @Test
    void delayHonoursRetryAfterElseBacksOff() {
        assertThat(SheetsRetry.delayMillis(0, "2")).isEqualTo(2000);
        assertThat(SheetsRetry.delayMillis(0, "3600")).isEqualTo(60_000);
        assertThat(SheetsRetry.delayMillis(2, "soon")).isBetween(2000L, 3999L);
    }

    @Test
    void retriesQuotaErrorsUntilSuccess() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        List<Long> delays = new ArrayList<>();
        String result = SheetsRetry.read(() -> {
            if (calls.incrementAndGet() <= 2) throw error(429, "3");
            return "ok";
        }, delays::add);
        assertThat(result).isEqualTo("ok");
        assertThat(calls).hasValue(3);
        assertThat(delays).containsExactly(3000L, 3000L);
    }

    @Test
    void givesUpAfterFourAttemptsAndSkipsOtherStatuses() {
        for (int[] statusAndCalls : new int[][] {{503, 4}, {403, 1}}) {
            AtomicInteger calls = new AtomicInteger();
            assertThatThrownBy(() -> SheetsRetry.read(() -> {
                calls.incrementAndGet();
                throw error(statusAndCalls[0], null);
            }, millis -> {})).isInstanceOf(HttpResponseException.class);
            assertThat(calls).hasValue(statusAndCalls[1]);
        }
    }
}
