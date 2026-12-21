package io.getskipper.android;

import static org.assertj.core.api.Assertions.assertThat;

import io.getskipper.core.TestIdHelper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;

class SkipperRuleTest {

    @Test
    void buildsTheSameIdsAsCore() {
        for (String name : new String[] {"com.example.AuthTest", "AuthTest", "com.example.Outer$Inner"}) {
            assertThat(SkipperRule.testId(name, "login[0]"))
                    .isEqualTo(TestIdHelper.buildFromClass(name, List.of("login")));
        }
        assertThat(SkipperRule.normalize("  A >\tB ")).isEqualTo(TestIdHelper.normalize("  A >\tB "));
    }

    @Test
    void skipsOnlyWhileDisabled() throws Throwable {
        Description test = Description.createTestDescription("com.example.AuthTest", "login");
        String id = "com/example/authtest.java > authtest > login";

        assertThat(run(new SkipperRule(Collections.singletonMap(id, Long.MAX_VALUE)), test)).isEmpty();
        assertThat(run(new SkipperRule(Collections.singletonMap(id, 0L)), test)).containsExactly("ran");
        assertThat(run(new SkipperRule(), test)).containsExactly("ran"); // no resource
    }

    private static List<String> run(SkipperRule rule, Description test) throws Throwable {
        List<String> ran = new ArrayList<>();
        try {
            rule.apply(new Statement() {
                @Override
                public void evaluate() {
                    ran.add("ran");
                }
            }, test).evaluate();
        } catch (org.junit.AssumptionViolatedException skipped) {
            // expected for disabled tests
        }
        return ran;
    }
}
