package io.getskipper.core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * Host side of the Android instrumented tests.
 *
 * <ul>
 *   <li>{@code export <dir>}: writes the disabled tests to {@code <dir>/skipper-disabled.tsv},
 *       to be packaged as a resource of the test APK.</li>
 *   <li>{@code sync <dir>}: adds the tests found in the JUnit XML results under {@code <dir>} to
 *       the spreadsheet. Requires {@code SKIPPER_MODE=sync}.</li>
 * </ul>
 */
public final class SkipperCli {

    private SkipperCli() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 2 || !(args[0].equals("export") || args[0].equals("sync"))) {
            throw new IllegalArgumentException("usage: SkipperCli export|sync <directory>");
        }
        SkipperConfig config = SkipperConfig.fromEnvironment();
        if (args[0].equals("export")) {
            SkipperResolver resolver = null;
            if (config != null) {
                resolver = new SkipperResolver(config);
                resolver.initialize();
                SkipperReporter.emitSummary(SkipperReporter.buildReport(resolver));
            }
            export(resolver, Path.of(args[1]));
        } else {
            sync(config, Path.of(args[1]));
        }
    }

    /** Without configuration the file is written empty, replacing any stale one. */
    static void export(SkipperResolver resolver, Path directory) throws IOException {
        List<String> lines = new ArrayList<>();
        if (resolver != null) {
            Instant now = Instant.now();
            for (Map.Entry<String, Instant> e : resolver.getCacheEntries().entrySet()) {
                if (e.getValue() != null && e.getValue().isAfter(now)) {
                    lines.add(e.getKey() + "\t" + e.getValue().toEpochMilli());
                }
            }
        }
        Files.createDirectories(directory);
        Files.write(directory.resolve("skipper-disabled.tsv"), lines, StandardCharsets.UTF_8);
    }

    private static void sync(SkipperConfig config, Path results) throws Exception {
        if (config == null || SkipperMode.fromEnvironment() != SkipperMode.SYNC) {
            throw new IllegalStateException(
                    "[skipper] sync needs SKIPPER_SPREADSHEET_ID and SKIPPER_MODE=sync");
        }
        Set<String> ids = testIds(results);
        // An empty set would make every row look removed.
        if (ids.isEmpty()) {
            throw new IllegalStateException("[skipper] no test results under " + results);
        }
        SkipperResolver resolver = new SkipperResolver(config);
        if (resolver.initialize() != SkipperResolver.Source.API) {
            throw new IOException("[skipper] the spreadsheet could not be loaded: not syncing");
        }
        new SheetsWriter(config, resolver.getSheetsService()).sync(ids);
    }

    /** The IDs of every test case in the {@code *.xml} results, skipped ones included. */
    static Set<String> testIds(Path results)
            throws IOException, ParserConfigurationException, SAXException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        List<File> files;
        try (Stream<Path> paths = Files.walk(results)) {
            files = paths.filter(p -> p.toString().endsWith(".xml")).map(Path::toFile).sorted().toList();
        }
        Set<String> ids = new LinkedHashSet<>();
        for (File file : files) {
            NodeList cases = builder.parse(file).getElementsByTagName("testcase");
            for (int i = 0; i < cases.getLength(); i++) {
                Element testCase = (Element) cases.item(i);
                String className = testCase.getAttribute("classname");
                String name = TestIdHelper.stripParamSuffix(testCase.getAttribute("name"));
                if (!className.isEmpty() && !name.isEmpty()) {
                    ids.add(TestIdHelper.buildFromClass(className, List.of(name)));
                }
            }
        }
        return ids;
    }
}
