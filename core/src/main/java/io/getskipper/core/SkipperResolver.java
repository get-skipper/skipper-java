package io.getskipper.core;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.api.services.sheets.v4.Sheets;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Determines whether a test should run based on the spreadsheet state.
 *
 * <p>Call {@link #initialize()} once (in a global setup hook) to fetch the spreadsheet
 * and populate the in-memory cache. Then call {@link #isTestEnabled(String)} for each test.
 *
 * <p>The cache can be serialized with {@link #marshalCache()} and restored with
 * {@link #fromMarshaledCache(byte[], SkipperConfig)} for sharing across JVM processes (e.g. Gradle workers).
 */
public final class SkipperResolver {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Where {@link #initialize()} got the test entries from. */
    public enum Source { API, CACHE, FAIL_OPEN }

    private final SkipperConfig config;

    /** Normalized test ID → disabledUntil (null = in sheet but no date set) */
    private Map<String, Instant> cache;

    /** Set by {@link #initialize()}; null in a resolver restored from a marshaled cache. */
    private Source source;

    /** Normalized test ID → optional spreadsheet columns (owner, issue, reason). */
    private Map<String, Map<String, String>> details = new HashMap<>();

    /** Reused by SheetsWriter to avoid re-authenticating */
    private Sheets sheetsService;

    public SkipperResolver(SkipperConfig config) {
        this.config = config;
    }

    /**
     * Fetches the spreadsheet and populates the in-memory cache.
     * Must be called before {@link #isTestEnabled(String)}.
     *
     * <p>Behaviour is controlled by three environment variables:
     * <ul>
     *   <li>{@code SKIPPER_CACHE_FILE} (default: {@code .skipper-cache.json}) — path to the
     *       on-disk cache file that is written after every successful fetch.</li>
     *   <li>{@code SKIPPER_CACHE_TTL} (default: {@code 300}) — maximum age in seconds for the
     *       on-disk cache to be used as a fallback when the API is unreachable.</li>
     *   <li>{@code SKIPPER_FAIL_OPEN} (default: {@code true}) — if the API fails <em>and</em>
     *       no valid cache exists, run all tests instead of throwing. Set to {@code false} to
     *       restore the original crash behaviour.</li>
     * </ul>
     *
     * @return where the entries came from; only {@link Source#API} means the spreadsheet was fetched
     */
    public Source initialize() throws IOException {
        String cacheFile = System.getenv().getOrDefault("SKIPPER_CACHE_FILE", ".skipper-cache.json");
        int cacheTtl = Integer.parseInt(
                System.getenv().getOrDefault("SKIPPER_CACHE_TTL", "300"));
        boolean failOpen = !"false".equalsIgnoreCase(
                System.getenv().getOrDefault("SKIPPER_FAIL_OPEN", "true"));
        return initialize(new SheetsClient(config), cacheFile, cacheTtl, failOpen);
    }

    /** {@link #initialize()} with the client and settings given, for tests. */
    Source initialize(SheetsClient client, String cacheFile, int cacheTtl, boolean failOpen)
            throws IOException {
        details = new HashMap<>();
        source = load(client, cacheFile, cacheTtl, failOpen);
        // After load(): a policy failure must not turn into a cache or fail-open fallback.
        QuarantinePolicy.checkMaxQuarantine(cache);
        return source;
    }

    /** Where the entries came from, or {@code null} when unknown. */
    public Source getSource() {
        return source;
    }

    /** The optional columns of a test; empty when it has none. */
    public Map<String, String> getDetails(String testId) {
        return details.getOrDefault(TestIdHelper.normalize(testId), Map.of());
    }

    private Source load(SheetsClient client, String cacheFile, int cacheTtl, boolean failOpen)
            throws IOException {
        try {
            FetchAllResult result = client.fetchAll();
            this.sheetsService = result.service();

            cache = new HashMap<>();
            for (TestEntry entry : result.entries()) {
                String key = TestIdHelper.normalize(entry.testId());
                cache.put(key, entry.disabledUntil());
                putDetails(key, entry);
            }
            SkipperLogger.logf("Resolver initialized with %d cached entries.", cache.size());
            writeCacheFile(cacheFile, cache);
            return Source.API;
        } catch (Exception err) {
            Map<String, Instant> fromCache = readCacheFile(cacheFile, cacheTtl, cacheKey());
            if (fromCache != null) {
                cache = fromCache;
                details = readCachedDetails(cacheFile);
                SkipperLogger.warn("Spreadsheet could not be loaded (" + err.getMessage()
                        + "), using on-disk cache (" + cacheFile + ").");
                return Source.CACHE;
            }
            if (failOpen) {
                cache = Collections.emptyMap();
                SkipperLogger.warn("Spreadsheet could not be loaded (" + err.getMessage()
                        + ") and no valid cache — running all tests (fail-open).");
                return Source.FAIL_OPEN;
            }
            if (err instanceof IOException ioEx) throw ioEx;
            throw new IOException("[skipper] Initialization failed", err);
        }
    }

    private void putDetails(String key, TestEntry entry) {
        Map<String, String> columns = new HashMap<>();
        if (!entry.owner().isEmpty()) columns.put("owner", entry.owner());
        if (!entry.issue().isEmpty()) columns.put("issue", entry.issue());
        if (!entry.reason().isEmpty()) columns.put("reason", entry.reason());
        if (!columns.isEmpty()) details.put(key, columns);
    }

    /** Identifies the data source (spreadsheet, sheet, reference sheets) of a cache file. */
    String cacheKey() {
        try {
            return MAPPER.writeValueAsString(java.util.Arrays.asList(
                    config.spreadsheetId(), config.sheetName(), config.referenceSheets()));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Writes the current in-memory cache to disk as JSON so it can be used as a fallback
     * on subsequent runs if the Sheets API is unavailable.
     */
    void writeCacheFile(String path, Map<String, Instant> entries) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("key", cacheKey());
            payload.put("savedAt", Instant.now().toString());
            Map<String, String> serialized = new HashMap<>();
            for (Map.Entry<String, Instant> e : entries.entrySet()) {
                serialized.put(e.getKey(), e.getValue() != null ? e.getValue().toString() : null);
            }
            payload.put("entries", serialized);
            payload.put("details", details);
            Files.writeString(Path.of(path), MAPPER.writeValueAsString(payload));
        } catch (Exception e) {
            SkipperLogger.warn("Could not write cache file \"" + path + "\": " + e.getMessage());
        }
    }

    /**
     * Reads the on-disk cache file and returns the entries if the file exists and is within
     * the TTL window and was written for {@code key}. Returns {@code null} if the file is
     * missing, unreadable, expired, written for another configuration, or an old file without a key.
     */
    static Map<String, Instant> readCacheFile(String path, int ttlSeconds, String key) {
        try {
            String json = Files.readString(Path.of(path));
            Map<String, Object> payload = MAPPER.readValue(json, new TypeReference<>() {});
            if (!java.util.Objects.equals(payload.get("key"), key)) return null;
            String savedAtStr = (String) payload.get("savedAt");
            if (savedAtStr == null) return null;
            Instant savedAt = Instant.parse(savedAtStr);
            long ageSeconds = Instant.now().getEpochSecond() - savedAt.getEpochSecond();
            if (ageSeconds > ttlSeconds) {
                SkipperLogger.logf("Cache file \"%s\" is %ds old (TTL=%ds) — ignoring.",
                        path, ageSeconds, ttlSeconds);
                return null;
            }
            @SuppressWarnings("unchecked")
            Map<String, String> raw = (Map<String, String>) payload.get("entries");
            if (raw == null) return null;
            Map<String, Instant> result = new HashMap<>();
            for (Map.Entry<String, String> e : raw.entrySet()) {
                result.put(e.getKey(), e.getValue() != null ? Instant.parse(e.getValue()) : null);
            }
            return result;
        } catch (Exception e) {
            return null;
        }
    }

    private static Map<String, Map<String, String>> readCachedDetails(String path) {
        try {
            var saved = MAPPER.readTree(Files.readString(Path.of(path))).get("details");
            return saved == null ? new HashMap<>()
                    : MAPPER.convertValue(saved, new TypeReference<>() {});
        } catch (Exception e) {
            return new HashMap<>();
        }
    }

    /**
     * Returns {@code true} if the test should run, {@code false} if it should be skipped.
     *
     * <ul>
     *   <li>Not in spreadsheet → {@code true} (opt-out model)</li>
     *   <li>In spreadsheet with no date → {@code true}</li>
     *   <li>In spreadsheet with past date → {@code true}</li>
     *   <li>In spreadsheet with future date → {@code false}</li>
     * </ul>
     */
    public boolean isTestEnabled(String testId) {
        if (cache == null) return true;
        String key = TestIdHelper.normalize(testId);
        if (!cache.containsKey(key)) return true;
        Instant until = cache.get(key);
        if (until == null) return true;
        return !until.isAfter(Instant.now());
    }

    /**
     * Returns the {@code disabledUntil} instant for the given test ID, or {@code null} if
     * the test is not in the spreadsheet or has no date set.
     */
    public Instant getDisabledUntil(String testId) {
        if (cache == null) return null;
        return cache.get(TestIdHelper.normalize(testId));
    }

    /** Returns the authenticated Sheets service, for reuse by {@link SheetsWriter}. */
    public Sheets getSheetsService() {
        return sheetsService;
    }

    /** Returns the config this resolver was created with. */
    public SkipperConfig getConfig() {
        return config;
    }

    /**
     * Serializes the cache to JSON bytes for cross-process sharing.
     * Dates are stored as ISO-8601 strings; absent dates as JSON {@code null}.
     */
    public byte[] marshalCache() throws IOException {
        Map<String, String> serializable = new HashMap<>();
        for (Map.Entry<String, Instant> e : cache.entrySet()) {
            serializable.put(e.getKey(), e.getValue() != null ? e.getValue().toString() : null);
        }
        return MAPPER.writeValueAsBytes(serializable);
    }

    /**
     * Restores a resolver from a previously marshaled cache (no network call needed).
     *
     * @param data JSON bytes produced by {@link #marshalCache()}
     * @param config the original config (needed if the restored resolver is used with SheetsWriter)
     */
    public static SkipperResolver fromMarshaledCache(byte[] data, SkipperConfig config)
            throws IOException {
        Map<String, String> raw = MAPPER.readValue(data, new TypeReference<>() {});
        SkipperResolver resolver = new SkipperResolver(config);
        resolver.cache = new HashMap<>();
        for (Map.Entry<String, String> e : raw.entrySet()) {
            resolver.cache.put(e.getKey(), e.getValue() != null ? Instant.parse(e.getValue()) : null);
        }
        return resolver;
    }

    /**
     * Creates a resolver pre-populated from a list of entries (for testing only).
     */
    public static SkipperResolver forTesting(SkipperConfig config, List<TestEntry> entries) {
        SkipperResolver resolver = new SkipperResolver(config);
        resolver.cache = new HashMap<>();
        for (TestEntry entry : entries) {
            String key = TestIdHelper.normalize(entry.testId());
            resolver.cache.put(key, entry.disabledUntil());
            resolver.putDetails(key, entry);
        }
        return resolver;
    }

    /**
     * Returns an unmodifiable view of the in-memory cache, mapping normalized test IDs to their
     * {@code disabledUntil} instants. Used by {@link SkipperReporter} to build the quarantine report.
     */
    public Map<String, Instant> getCacheEntries() {
        return cache != null ? Collections.unmodifiableMap(cache) : Collections.emptyMap();
    }

    /** Serializes an empty cache (for testing). */
    byte[] marshalEmptyCache() throws IOException {
        if (cache == null) cache = new HashMap<>();
        return marshalCache();
    }

    /** Populates the cache directly from a list of entries (for testing). */
    void injectCacheForTest(List<TestEntry> entries) {
        cache = new HashMap<>();
        for (TestEntry entry : entries) {
            cache.put(TestIdHelper.normalize(entry.testId()), entry.disabledUntil());
        }
    }
}
