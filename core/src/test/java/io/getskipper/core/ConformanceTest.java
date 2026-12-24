package io.getskipper.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.api.services.sheets.v4.Sheets;
import com.google.api.services.sheets.v4.model.BatchUpdateSpreadsheetRequest;
import com.google.api.services.sheets.v4.model.Sheet;
import com.google.api.services.sheets.v4.model.SheetProperties;
import com.google.api.services.sheets.v4.model.Spreadsheet;
import com.google.api.services.sheets.v4.model.ValueRange;
import io.getskipper.core.credentials.Base64Credentials;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Runs conformance/cases.json, shared by every Skipper port (master copy: get-skipper/skipper). */
class ConformanceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Tab name to rows, header included. */
    private final Map<String, List<List<Object>>> tabs = new LinkedHashMap<>();
    private boolean apiDown;
    private final Sheets service = mock(Sheets.class, RETURNS_DEEP_STUBS);

    static Stream<JsonNode> normalize() throws IOException { return section("normalize"); }
    static Stream<JsonNode> dates() throws IOException { return section("dates"); }
    static Stream<JsonNode> merge() throws IOException { return section("merge"); }
    static Stream<JsonNode> fallback() throws IOException { return section("fallback"); }
    static Stream<JsonNode> sync() throws IOException { return section("sync"); }

    private static Stream<JsonNode> section(String name) throws IOException {
        // The fixtures are at the repository root; the tests run from the module or below it.
        Path dir = Path.of("").toAbsolutePath();
        while (!Files.exists(dir.resolve("conformance/cases.json"))) {
            dir = java.util.Objects.requireNonNull(dir.getParent(), "conformance/cases.json not found");
        }
        JsonNode cases = MAPPER.readTree(dir.resolve("conformance/cases.json").toFile()).get(name);
        List<JsonNode> list = new ArrayList<>();
        cases.forEach(list::add);
        return list.stream();
    }

    @ParameterizedTest
    @MethodSource
    void normalize(JsonNode c) {
        assertThat(TestIdHelper.normalize(c.get("input").asText())).isEqualTo(c.get("expected").asText());
    }

    @ParameterizedTest
    @MethodSource
    void dates(JsonNode c) throws IOException {
        tabs.put("primary", rows(List.of(List.of("a > t", c.get("cell").asText()))));
        Instant until = client(config("primary")).fetchAll().entries().get(0).disabledUntil();
        assertThat(until).isEqualTo(instant(c.get("expected")));
    }

    @ParameterizedTest
    @MethodSource
    void merge(JsonNode c) throws IOException {
        tabs.put("primary", rows(pairs(c.get("primary"))));
        List<String> references = new ArrayList<>();
        for (int i = 0; i < c.get("references").size(); i++) {
            tabs.put("ref" + i, rows(pairs(c.get("references").get(i))));
            references.add("ref" + i);
        }
        Map<String, Instant> got = new HashMap<>();
        for (TestEntry e : client(config("primary", references)).fetchAll().entries()) {
            got.put(TestIdHelper.normalize(e.testId()), e.disabledUntil());
        }
        Map<String, Instant> expected = new HashMap<>();
        c.get("expected").fields().forEachRemaining(f -> expected.put(f.getKey(), instant(f.getValue())));
        assertThat(got).isEqualTo(expected);
    }

    @ParameterizedTest
    @MethodSource
    void fallback(JsonNode c, @TempDir Path dir) throws IOException {
        tabs.put("primary", rows(List.of(List.of("a > t", "2999-01-01"))));
        tabs.put("other", tabs.get("primary"));
        Path cache = dir.resolve("cache.json");
        String state = c.get("cache").asText();
        if (!state.equals("none")) {
            SkipperConfig seed = config(state.equals("other-config") ? "other" : "primary");
            new SkipperResolver(seed).initialize(client(seed), cache.toString(), 300, true);
            if (state.equals("expired")) {
                ObjectNode data = (ObjectNode) MAPPER.readTree(cache.toFile());
                data.put("savedAt", Instant.EPOCH.toString());
                Files.writeString(cache, data.toString());
            }
        }

        apiDown = c.get("fetch").asText().equals("error");
        SkipperResolver resolver = new SkipperResolver(config("primary"));
        SheetsClient client = client(config("primary"));
        boolean failOpen = c.get("failOpen").asBoolean();
        String source = c.get("source").asText();
        if (source.equals("error")) {
            assertThatThrownBy(() -> resolver.initialize(client, cache.toString(), 300, failOpen))
                    .hasMessageContaining("API down");
            return;
        }
        SkipperResolver.Source got = resolver.initialize(client, cache.toString(), 300, failOpen);
        assertThat(got.name().toLowerCase().replace('_', '-')).isEqualTo(source);
        assertThat(resolver.isTestEnabled("a > t")).isEqualTo(c.get("enabled").asBoolean());
    }

    @ParameterizedTest
    @MethodSource
    void sync(JsonNode c) throws IOException {
        tabs.put("primary", rows(strings(c.get("primary")).stream().map(id -> List.of(id, "")).toList()));
        tabs.put("reference", rows(strings(c.get("reference")).stream().map(id -> List.of(id, "")).toList()));
        SkipperConfig config = config("primary", List.of("reference"));
        SheetsWriter writer = new SheetsWriter(config, service);
        writer.setFetcher(client(config)::fetchAll);
        writer.setAllowDeletes(c.get("allowDelete").asBoolean());

        writer.sync(strings(c.get("discovered")));

        List<Integer> deleted = new ArrayList<>();
        ArgumentCaptor<BatchUpdateSpreadsheetRequest> batch =
                ArgumentCaptor.forClass(BatchUpdateSpreadsheetRequest.class);
        verify(service.spreadsheets(), atLeast(0)).batchUpdate(eq("sheet-id"), batch.capture());
        batch.getAllValues().forEach(b -> b.getRequests().forEach(
                r -> deleted.add(r.getDeleteDimension().getRange().getStartIndex())));

        List<String> appended = new ArrayList<>();
        ArgumentCaptor<ValueRange> values = ArgumentCaptor.forClass(ValueRange.class);
        verify(service.spreadsheets().values(), atLeast(0)).append(anyString(), anyString(), values.capture());
        values.getAllValues().forEach(v -> v.getValues().forEach(row -> appended.add((String) row.get(0))));

        List<Integer> expectedDeleted = new ArrayList<>();
        c.get("deletedRows").forEach(n -> expectedDeleted.add(n.asInt()));
        assertThat(deleted).isEqualTo(expectedDeleted);
        assertThat(appended).isEqualTo(strings(c.get("appended")));
    }

    /** The real client over a fake Google service. */
    private SheetsClient client(SkipperConfig config) throws IOException {
        List<Sheet> sheets = new ArrayList<>();
        for (String title : tabs.keySet()) {
            sheets.add(new Sheet().setProperties(
                    new SheetProperties().setTitle(title).setSheetId(sheets.size())));
        }
        var metadata = service.spreadsheets().get("sheet-id");
        doAnswer(i -> {
            if (apiDown) throw new IOException("API down");
            return new Spreadsheet().setSheets(sheets);
        }).when(metadata).execute();
        for (var tab : tabs.entrySet()) {
            var request = mock(Sheets.Spreadsheets.Values.Get.class);
            when(request.execute()).thenReturn(new ValueRange().setValues(tab.getValue()));
            when(service.spreadsheets().values().get("sheet-id", tab.getKey())).thenReturn(request);
        }
        SheetsClient client = spy(new SheetsClient(config, false));
        doReturn(service).when(client).buildService();
        return client;
    }

    private static SkipperConfig config(String sheetName) {
        return config(sheetName, List.of());
    }

    private static SkipperConfig config(String sheetName, List<String> references) {
        return SkipperConfig.builder("sheet-id", new Base64Credentials(""))
                .sheetName(sheetName)
                .referenceSheets(references)
                .build();
    }

    private static List<List<Object>> rows(List<? extends List<String>> data) {
        List<List<Object>> rows = new ArrayList<>();
        rows.add(List.of("testId", "disabledUntil"));
        data.forEach(r -> rows.add(new ArrayList<Object>(r)));
        return rows;
    }

    private static List<List<String>> pairs(JsonNode node) {
        List<List<String>> pairs = new ArrayList<>();
        node.forEach(n -> pairs.add(strings(n)));
        return pairs;
    }

    private static List<String> strings(JsonNode node) {
        List<String> list = new ArrayList<>();
        node.forEach(n -> list.add(n.asText()));
        return list;
    }

    private static Instant instant(JsonNode node) {
        return node.isNull() ? null : Instant.parse(node.asText());
    }
}
