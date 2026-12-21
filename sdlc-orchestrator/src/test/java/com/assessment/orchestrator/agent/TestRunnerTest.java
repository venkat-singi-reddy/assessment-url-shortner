package com.assessment.orchestrator.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.assessment.orchestrator.agent.Artifacts.TestReport;
import com.assessment.orchestrator.engine.TransientFailure;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

@DisabledOnOs(value = OS.WINDOWS, disabledReason = "uses sh in place of Maven")
class TestRunnerTest {

    @TempDir
    Path workspace;

    @Test
    void readsTheTestReports() throws Exception {
        Files.writeString(workspace.resolve("report.xml"), """
                <testsuite>
                  <testcase classname="com.example.ATest" name="works"/>
                  <testcase classname="com.example.ATest" name="later"><skipped/></testcase>
                </testsuite>""");

        TestReport report = runner("mkdir -p target/surefire-reports && cp report.xml target/surefire-reports/")
                .execute(null);

        assertThat(report.tests()).isEqualTo(2);
        assertThat(report.skipped()).isEqualTo(1);
        assertThat(report.passed()).containsExactly("ATest.works");
    }

    @Test
    void tellsBrokenCodeFromABrokenConnection() {
        assertThatThrownBy(() -> runner("echo '[ERROR] ATest.works expected 1'; exit 1").execute(null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ATest.works expected 1");
        assertThatThrownBy(() -> runner("echo 'Could not transfer artifact x'; exit 1").execute(null))
                .isInstanceOf(TransientFailure.class);
    }

    @Test
    void hidesTheEnvironmentFromGeneratedCode() throws Exception {
        // Maven sets this variable in every test JVM's parent; any variable off the list would do.
        Shell.Result result = Shell.run(workspace, List.of("sh", "-c", "env"));

        assertThat(result.output()).contains("PATH=").doesNotContain("ANTHROPIC").doesNotContain("MAVEN_CMD_LINE_ARGS");
    }

    private TestRunner runner(String script) {
        return new TestRunner(workspace, List.of("sh", "-c", script));
    }
}
