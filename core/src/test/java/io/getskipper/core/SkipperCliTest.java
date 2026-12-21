package io.getskipper.core;

import static org.assertj.core.api.Assertions.assertThat;

import io.getskipper.core.credentials.FileCredentials;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkipperCliTest {

    @TempDir Path directory;

    @Test
    void exportsOnlyTheDisabledTests() throws Exception {
        SkipperConfig config =
                SkipperConfig.builder("sheet", new FileCredentials("unused.json")).build();
        SkipperCli.export(SkipperResolver.forTesting(config, List.of(
                new TestEntry("A > Off", Instant.parse("2099-01-01T00:00:00Z"), ""),
                new TestEntry("A > Expired", Instant.parse("2000-01-01T00:00:00Z"), ""),
                new TestEntry("A > On", null, ""))), directory);

        assertThat(Files.readAllLines(directory.resolve("skipper-disabled.tsv")))
                .containsExactly("a > off\t4070908800000");
    }

    @Test
    void readsTestIdsFromJUnitResults() throws Exception {
        Files.writeString(directory.resolve("TEST-device.xml"), """
                <testsuite>
                  <testcase classname="com.example.AuthTest" name="login[0]"/>
                  <testcase classname="com.example.AuthTest" name="login[1]"/>
                  <testcase classname="com.example.AuthTest" name="logout"><skipped/></testcase>
                </testsuite>
                """);

        assertThat(SkipperCli.testIds(directory)).containsExactly(
                "com/example/AuthTest.java > AuthTest > login",
                "com/example/AuthTest.java > AuthTest > logout");
    }
}
