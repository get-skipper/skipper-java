package io.getskipper.android;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.Assume;
import org.junit.rules.TestRule;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;

/**
 * JUnit 4 rule for Android instrumented tests. The device never reads the spreadsheet: the
 * build exports the disabled tests into the {@code skipper-disabled.tsv} resource of the test
 * APK ({@code io.getskipper.core.SkipperCli export}), and this rule skips them.
 */
public final class SkipperRule implements TestRule {

    private static final String RESOURCE = "/skipper-disabled.tsv";
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern PARAM_SUFFIX = Pattern.compile("\\[.*]$");

    /** Normalized test ID → instant (epoch milliseconds) the test is re-enabled. */
    private final Map<String, Long> disabled;

    public SkipperRule() {
        this(load());
    }

    SkipperRule(Map<String, Long> disabled) {
        this.disabled = disabled;
    }

    @Override
    public Statement apply(final Statement base, final Description description) {
        return new Statement() {
            @Override
            public void evaluate() throws Throwable {
                if (description.getMethodName() != null) {
                    String id = testId(description.getClassName(), description.getMethodName());
                    Long until = disabled.get(normalize(id));
                    if (until != null && until > System.currentTimeMillis()) {
                        System.out.println("[skipper] SKIP " + id);
                        Assume.assumeTrue("[skipper] " + id + " is disabled", false);
                    }
                }
                base.evaluate();
            }
        };
    }

    /** Same format as {@code io.getskipper.core.TestIdHelper.buildFromClass}. */
    static String testId(String className, String methodName) {
        int dot = className.lastIndexOf('.');
        String simple = className.substring(dot + 1);
        String outer = simple.contains("$") ? simple.substring(0, simple.indexOf('$')) : simple;
        String path = className.substring(0, dot + 1).replace('.', '/') + outer + ".java";
        String method = PARAM_SUFFIX.matcher(methodName).replaceAll("").trim();
        return path + " > " + simple.replace("$", " > ") + " > " + method;
    }

    static String normalize(String testId) {
        return WHITESPACE.matcher(testId.trim()).replaceAll(" ").toLowerCase(Locale.ROOT);
    }

    private static Map<String, Long> load() {
        Map<String, Long> entries = new HashMap<>();
        InputStream stream = SkipperRule.class.getResourceAsStream(RESOURCE);
        if (stream == null) {
            System.out.println("[skipper] WARN: " + RESOURCE + " not in the test APK — running all tests");
            return entries;
        }
        try (BufferedReader reader =
                new BufferedReader(new InputStreamReader(stream, Charset.forName("UTF-8")))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int tab = line.lastIndexOf('\t');
                if (tab > 0) {
                    entries.put(line.substring(0, tab), Long.parseLong(line.substring(tab + 1)));
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("[skipper] cannot read " + RESOURCE, e);
        }
        return entries;
    }
}
