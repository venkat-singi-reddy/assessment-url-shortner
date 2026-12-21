package com.assessment.orchestrator.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.assessment.orchestrator.agent.Artifacts.CodebaseReport;
import com.assessment.orchestrator.agent.Artifacts.Impact;
import com.assessment.orchestrator.agent.Artifacts.Integration;
import com.assessment.orchestrator.agent.Artifacts.Release;
import com.assessment.orchestrator.agent.Artifacts.TestReport;
import com.assessment.orchestrator.agent.Artifacts.WorkPlan;
import com.assessment.orchestrator.engine.Agent;
import com.assessment.orchestrator.engine.Engine;
import com.assessment.orchestrator.engine.RunState;
import com.assessment.orchestrator.engine.RunState.Answer;
import com.assessment.orchestrator.engine.RunState.Decision;
import com.assessment.orchestrator.engine.RunState.Options;
import com.assessment.orchestrator.engine.RunState.RunStatus;
import com.assessment.orchestrator.governance.AuditLog;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The real agents on a copy of the real service. Only the Maven run is replaced, by an agent that
 * reports the planned tests as passed, so these tests finish in seconds.
 */
class SdlcFlowTest {

    private static final Agent ALL_TESTS_PASS = Agent.of("fake-test-runner", context -> new TestReport(1, 0, 0,
            context.output(StageIds.WORK_PLAN, WorkPlan.class).acceptanceCriteria().stream()
                    .map(Artifacts.Criterion::test).toList(), 1));

    @TempDir
    Path temporary;
    private Path source;
    private Path runDirectory;
    private final RunState state = new RunState();

    @BeforeEach
    void copyService() throws Exception {
        source = temporary.resolve("source");
        runDirectory = Files.createDirectories(temporary.resolve("run"));
        new SourceTree(Path.of("../url-shortener").toAbsolutePath().normalize()).copyTo(source);
    }

    @ParameterizedTest
    @CsvSource({
            "Let API clients shorten many URLs with one call, bulk-create",
            "Our click numbers are wrong: do not count bot traffic as clicks, ignore-bots",
            "Block links to a list of host names, blocked-hosts",
            "Give links a default expiry, default-expiry"})
    void everyPlaybookAppliesToTheCurrentServiceAndPassesTheGates(String requirement, String playbook) {
        assertThat(run(requirement, "tester")).isEqualTo(RunStatus.SUCCEEDED);

        assertThat(state.lastOutput(StageIds.WORK_PLAN, WorkPlan.class).playbook()).isEqualTo(playbook);
        assertThat(runDirectory.resolve("change.patch")).isNotEmptyFile();
    }

    @Test
    void neverChangesTheSourceProject() {
        String before = new SourceTree(source).fingerprint();

        run("Our click numbers are wrong: do not count bot traffic as clicks", "tester");

        assertThat(new SourceTree(source).fingerprint()).isEqualTo(before);
    }

    @Test
    void findsTheComponentsAroundAChange() {
        run("Our click numbers are wrong: do not count bot traffic as clicks", "tester");

        CodebaseReport report = state.lastOutput(StageIds.CODEBASE, CodebaseReport.class);
        assertThat(report.impacts()).extracting(Impact::component).contains("RedirectController", "ClickRecorder");
        assertThat(report.endpoints()).contains("GET /api/v1/links/{id}/analytics", "PATCH /api/v1/links/{id}");
    }

    @Test
    void asksInsteadOfGuessingAndReplansWhenTheAnswerChanges() {
        assertThat(run("Make the short links safer", null)).isEqualTo(RunStatus.WAITING_FOR_HUMAN);
        assertThat(state.stages).containsKey(StageIds.CLARIFICATION).doesNotContainKey("task:block-check");

        state.answers.put("safer", new Answer("block-hosts", "Ann", false));
        run("Make the short links safer", null);
        approve(StageIds.DESIGN_APPROVAL);
        run("Make the short links safer", null);
        assertThat(state.stages).containsKey("task:block-check");

        state.answers.put("safer", new Answer("limit-lifetime", "Ann", false));
        assertThat(run("Make the short links safer", null)).isEqualTo(RunStatus.WAITING_FOR_HUMAN);

        assertThat(state.stages).containsKey("task:lifetime-code").doesNotContainKey("task:block-check");
        assertThat(state.stage(StageIds.DESIGN_APPROVAL).status)
                .as("the approval was for the other design").isEqualTo(RunState.StageStatus.WAITING_FOR_HUMAN);
    }

    @Test
    void aRequirementNobodyPreparedStopsWithAnExplanation() {
        assertThat(run("Translate the page into French", "tester")).isEqualTo(RunStatus.STOPPED);
        assertThat(state.statusReason).contains("--author claude");
    }

    @Test
    void reportsCommandsThatApplyAndUndoThePatchWhereverTheDirectoriesAre() throws Exception {
        Shell.mustRun(temporary, "git", "init", "-q");
        String before = new SourceTree(source).fingerprint();
        run("Let API clients shorten many URLs with one call", "tester");
        Release release = state.lastOutput(StageIds.RELEASE, Release.class);

        Shell.mustRun(temporary, release.applyWith().split(" "));
        assertThat(source.resolve("docs/bulk-create.md")).exists();

        Shell.mustRun(temporary, release.undoWith().split(" "));
        assertThat(new SourceTree(source).fingerprint()).isEqualTo(before);
    }

    @Test
    void refusesToReleaseAWorkspaceThatChangedAfterApproval() throws Exception {
        String requirement = "Let API clients shorten many URLs with one call";
        run(requirement, null);
        approve(StageIds.DESIGN_APPROVAL);
        run(requirement, null);
        assertThat(state.lastOutput(StageIds.INTEGRATION, Integration.class).changedFiles()).hasSize(5);
        Path workspace = runDirectory.resolve("workspace");
        Files.writeString(workspace.resolve("docs/bulk-create.md"), "tampered");
        Shell.mustRun(workspace, "git", "add", "-A");
        approve(StageIds.RELEASE_APPROVAL);

        assertThat(run(requirement, null)).isEqualTo(RunStatus.STOPPED);
        assertThat(state.statusReason).contains("changed after it was tested");
    }

    private RunStatus run(String requirement, String autoApprover) {
        state.runId = "test";
        state.requirement = requirement;
        state.options = new Options(source.toString(), "playbook", autoApprover, Map.of());
        AuditLog audit = new AuditLog(runDirectory.resolve("audit.jsonl"), Clock.systemUTC(), event -> { });
        SdlcPlanner planner = new SdlcPlanner(new SourceTree(source), runDirectory, Map.of(), ALL_TESTS_PASS);
        return new Engine(planner, state, runDirectory, audit, Engine.Limits.DEFAULT).run();
    }

    private void approve(String checkpoint) {
        state.decisions.put(checkpoint, new Decision(true, "Ann", "", state.stage(checkpoint).inputHash, false,
                Instant.now()));
    }
}
