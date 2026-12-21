package io.getskipper.junit4;

import io.getskipper.core.SheetsWriter;
import io.getskipper.core.SkipperConfig;
import io.getskipper.core.SkipperMode;
import io.getskipper.core.SkipperReporter;
import io.getskipper.core.SkipperResolver;
import io.getskipper.core.TestIdHelper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.Assume;
import org.junit.rules.TestRule;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;

/**
 * JUnit 4 rule that skips tests disabled in the Skipper spreadsheet. Configured through the
 * {@code SKIPPER_*} environment variables; inactive when {@code SKIPPER_SPREADSHEET_ID} is unset.
 *
 * <pre>{@code
 * @Rule public SkipperRule skipper = new SkipperRule();   // Java
 * @get:Rule val skipper = SkipperRule()                   // Kotlin
 * }</pre>
 *
 * <p>The spreadsheet is fetched once per JVM. JUnit 4 has no end-of-run hook under Gradle, so the
 * quarantine report and the sync run in a JVM shutdown hook. Sync needs a single test JVM
 * ({@code maxParallelForks = 1}, the default).
 */
public final class SkipperRule implements TestRule {

    private static final Set<String> DISCOVERED = ConcurrentHashMap.newKeySet();
    private static boolean initialized;
    private static SkipperResolver shared;

    private final SkipperResolver resolver;

    public SkipperRule() {
        this.resolver = null;
    }

    SkipperRule(SkipperResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    public Statement apply(Statement base, Description description) {
        return new Statement() {
            @Override
            public void evaluate() throws Throwable {
                SkipperResolver active = resolver != null ? resolver : sharedResolver();
                // A @ClassRule has no method name: nothing to gate.
                if (active != null && description.getMethodName() != null) {
                    skipIfDisabled(active, testId(description));
                }
                base.evaluate();
            }
        };
    }

    static String testId(Description description) {
        return TestIdHelper.buildFromClass(description.getClassName(),
                java.util.List.of(TestIdHelper.stripParamSuffix(description.getMethodName())));
    }

    private static void skipIfDisabled(SkipperResolver resolver, String testId) {
        DISCOVERED.add(testId);
        if (!resolver.isTestEnabled(testId)) {
            Instant until = resolver.getDisabledUntil(testId);
            String reason = "[skipper] " + testId + " disabled until " + until.toString().substring(0, 10);
            System.out.println(reason);
            Assume.assumeTrue(reason, false);
        }
    }

    /** A failed fetch is retried (and rethrown) by every test, so SKIPPER_FAIL_OPEN=false fails them all. */
    private static synchronized SkipperResolver sharedResolver() {
        if (!initialized) {
            SkipperConfig config = SkipperConfig.fromEnvironment();
            if (config != null) {
                SkipperResolver candidate = new SkipperResolver(config);
                try {
                    candidate.initialize();
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                shared = candidate;
                Runtime.getRuntime().addShutdownHook(new Thread(() -> finish(candidate)));
            }
            initialized = true;
        }
        return shared;
    }

    private static void finish(SkipperResolver resolver) {
        // Without a Sheets service the fetch never succeeded: there is nothing safe to sync into.
        if (SkipperMode.fromEnvironment() == SkipperMode.SYNC && resolver.getSheetsService() != null) {
            try {
                new SheetsWriter(resolver.getConfig(), resolver.getSheetsService()).sync(DISCOVERED);
            } catch (Exception e) {
                System.err.println("[skipper] Sync failed: " + e.getMessage());
            }
        }
        try {
            SkipperReporter.emitSummary(SkipperReporter.buildReport(resolver));
        } catch (Exception e) {
            System.err.println("[skipper] Could not emit quarantine report: " + e.getMessage());
        }
    }
}
