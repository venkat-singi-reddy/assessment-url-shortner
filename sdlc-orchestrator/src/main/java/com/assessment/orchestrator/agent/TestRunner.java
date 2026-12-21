package com.assessment.orchestrator.agent;

import com.assessment.orchestrator.agent.Artifacts.TestReport;
import com.assessment.orchestrator.engine.Agent;
import com.assessment.orchestrator.engine.StageContext;
import com.assessment.orchestrator.engine.TransientFailure;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Builds the workspace and runs its complete test suite, old tests included. */
public final class TestRunner implements Agent {

    private final Path workspace;
    private final List<String> command;

    public TestRunner(Path workspace) {
        this(workspace, List.of(
                System.getProperty("os.name").startsWith("Windows") ? "mvn.cmd" : "mvn", "-B", "-ntp", "test"));
    }

    TestRunner(Path workspace, List<String> command) {
        this.workspace = workspace;
        this.command = command;
    }

    @Override
    public String name() {
        return "test-runner";
    }

    @Override
    public TestReport execute(StageContext context) throws Exception {
        Path reports = workspace.resolve("target/surefire-reports");
        SourceTree.delete(reports); // results of an earlier attempt must not count for this one
        long start = System.nanoTime();
        Shell.Result build = Shell.run(workspace, command);
        long durationMs = (System.nanoTime() - start) / 1_000_000;
        if (build.exitCode() != 0) {
            if (build.output().contains("Could not transfer artifact")) {
                throw new TransientFailure("Dependencies could not be downloaded");
            }
            List<String> errors = build.output().lines().filter(line -> line.startsWith("[ERROR]")).toList();
            // Maven indents the lines of its summary that name the failed tests.
            String headline = errors.stream().filter(line -> line.startsWith("[ERROR]   ")).findFirst()
                    .or(() -> errors.stream().findFirst()).orElse("no details");
            throw new IllegalStateException("Build or tests failed: " + headline.replaceFirst("\\[ERROR]\\s*", "")
                    + "\n" + errors.stream().limit(40).collect(Collectors.joining("\n")));
        }
        return read(reports, durationMs);
    }

    private static TestReport read(Path reports, long durationMs) throws Exception {
        int tests = 0;
        int skipped = 0;
        int failures = 0;
        List<String> passed = new ArrayList<>();
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        for (Path file : reportFiles(reports)) {
            NodeList cases = factory.newDocumentBuilder().parse(file.toFile()).getElementsByTagName("testcase");
            for (int i = 0; i < cases.getLength(); i++) {
                Element test = (Element) cases.item(i);
                tests++;
                if (test.getElementsByTagName("skipped").getLength() > 0) {
                    skipped++;
                } else if (test.getElementsByTagName("failure").getLength() > 0
                        || test.getElementsByTagName("error").getLength() > 0) {
                    failures++;
                } else {
                    String type = test.getAttribute("classname");
                    passed.add(type.substring(type.lastIndexOf('.') + 1) + "." + test.getAttribute("name"));
                }
            }
        }
        passed.sort(null);
        return new TestReport(tests, failures, skipped, passed, durationMs);
    }

    private static List<Path> reportFiles(Path reports) throws IOException {
        if (!Files.isDirectory(reports)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(reports)) {
            return files.filter(file -> file.toString().endsWith(".xml")).sorted().toList();
        }
    }
}
