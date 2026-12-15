package io.getskipper.core;

import com.google.api.client.http.LowLevelHttpRequest;
import com.google.api.client.http.LowLevelHttpResponse;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import com.google.api.services.sheets.v4.Sheets;
import io.getskipper.core.credentials.FileCredentials;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Sync reads the sheet, then re-reads it right before writing (concurrent jobs). */
class SheetsWriterSyncTest {

    private static final SkipperConfig CONFIG = SkipperConfig.builder(
            "id", new FileCredentials("./service-account-skipper-bot.json")).build();

    private final List<String> requests = new ArrayList<>();

    private Sheets service() {
        MockHttpTransport transport = new MockHttpTransport() {
            @Override
            public LowLevelHttpRequest buildRequest(String method, String url) {
                return new MockLowLevelHttpRequest(url) {
                    @Override
                    public LowLevelHttpResponse execute() throws IOException {
                        requests.add(method + " " + url + " " + (getStreamingContent() == null
                                ? "" : getContentAsString()));
                        return new MockLowLevelHttpResponse().setContentType("application/json")
                                .setContent("{}");
                    }
                };
            }
        };
        return new Sheets.Builder(transport, GsonFactory.getDefaultInstance(), null)
                .setApplicationName("test").build();
    }

    private static FetchAllResult result(Sheets svc, String... ids) {
        List<String> header = List.of("testId");
        List<List<Object>> rows = new ArrayList<>();
        rows.add(new ArrayList<>(header));
        List<TestEntry> entries = new ArrayList<>();
        for (String id : ids) {
            rows.add(new ArrayList<>(List.of(id)));
            entries.add(new TestEntry(id, null, ""));
        }
        return new FetchAllResult(new SheetFetchResult("S", 7, rows, header, entries), entries, svc);
    }

    private SheetsWriter writer(Sheets svc, AtomicInteger reads, FetchAllResult... results) {
        SheetsWriter w = new SheetsWriter(CONFIG, svc);
        w.setFetcher(() -> results[Math.min(reads.getAndIncrement(), results.length - 1)]);
        return w;
    }

    @Test
    void sync_skipsAppend_whenAnotherJobAddedTheId() throws Exception {
        Sheets svc = service();
        AtomicInteger reads = new AtomicInteger();
        writer(svc, reads, result(svc), result(svc, "a > t")).sync(List.of("a > t"));

        assertThat(requests).isEmpty();
        assertThat(reads.get()).isEqualTo(2);
    }

    @Test
    void sync_readsOnce_whenUpToDate() throws Exception {
        Sheets svc = service();
        AtomicInteger reads = new AtomicInteger();
        writer(svc, reads, result(svc, "a > t")).sync(List.of("a > t"));

        assertThat(requests).isEmpty();
        assertThat(reads.get()).isEqualTo(1);
    }

    @Test
    void sync_appendsTheIdsOfTheFreshRead() throws Exception {
        Sheets svc = service();
        AtomicInteger reads = new AtomicInteger();
        // first read misses "a > one"; the fresh read shows another job already added it
        writer(svc, reads, result(svc), result(svc, "a > one")).sync(List.of("a > one", "a > two"));

        assertThat(requests).hasSize(1);
        assertThat(requests.get(0)).contains("a > two").doesNotContain("a > one");
    }
}
