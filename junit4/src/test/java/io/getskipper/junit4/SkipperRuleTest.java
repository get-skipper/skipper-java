package io.getskipper.junit4;

import static org.assertj.core.api.Assertions.assertThat;

import io.getskipper.core.SkipperConfig;
import io.getskipper.core.SkipperResolver;
import io.getskipper.core.TestEntry;
import io.getskipper.core.credentials.FileCredentials;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;
import org.junit.runner.notification.RunListener;

class SkipperRuleTest {

    static final List<String> RAN = new ArrayList<>();

    /** Run through JUnitCore below, not by Gradle (nested classes are excluded from JUnit 5 discovery). */
    public static class Sample {
        private static final String PREFIX = "io/getskipper/junit4/SkipperRuleTest.java > SkipperRuleTest > Sample > ";

        @org.junit.Rule
        public SkipperRule skipper = new SkipperRule(SkipperResolver.forTesting(
                SkipperConfig.builder("sheet", new FileCredentials("unused.json")).build(),
                List.of(new TestEntry(PREFIX + "disabled", Instant.parse("2099-01-01T00:00:00Z"), ""),
                        new TestEntry(PREFIX + "expired", Instant.parse("2000-01-01T00:00:00Z"), ""))));

        @org.junit.Before
        public void before() {
            RAN.add("before");
        }

        @org.junit.Test
        public void disabled() {
            RAN.add("disabled");
        }

        @org.junit.Test
        public void expired() {
            RAN.add("expired");
        }
    }

    @Test
    void skipsOnlyTestsDisabledInTheFuture() {
        List<String> skipped = new ArrayList<>();
        JUnitCore core = new JUnitCore();
        core.addListener(new RunListener() {
            @Override
            public void testAssumptionFailure(Failure failure) {
                skipped.add(failure.getDescription().getMethodName());
            }
        });

        Result result = core.run(Sample.class);

        assertThat(result.wasSuccessful()).isTrue();
        assertThat(skipped).containsExactly("disabled");
        // @Before must not run for a skipped test.
        assertThat(RAN).containsExactly("before", "expired");
    }
}
