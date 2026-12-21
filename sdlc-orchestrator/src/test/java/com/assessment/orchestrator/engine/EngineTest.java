package com.assessment.orchestrator.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.assessment.orchestrator.engine.Engine.Limits;
import com.assessment.orchestrator.engine.Engine.Planner;
import com.assessment.orchestrator.engine.RunState.Decision;
import com.assessment.orchestrator.engine.RunState.RunStatus;
import com.assessment.orchestrator.engine.RunState.StageStatus;
import com.assessment.orchestrator.governance.AuditLog;
import com.assessment.orchestrator.governance.AuditLog.Event;
import com.assessment.orchestrator.governance.AuditLog.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(20)
class EngineTest {

    private static final Limits LIMITS = new Limits(2, 60, Duration.ofMillis(1));

    @TempDir
    Path directory;

    private final RunState state = new RunState();

    // ---- order and parallelism ----

    @Test
    void independentStagesRunAtTheSameTimeAndMeetAtTheNextOne() {
        CyclicBarrier bothRunning = new CyclicBarrier(2);
        Agent waitsForTheOther = Agent.of("a", context -> bothRunning.await(5, TimeUnit.SECONDS) >= 0);
        Agent join = Agent.of("join", context -> context.has("left") && context.has("right"));

        RunStatus status = run(
                Stage.agent("left", Set.of(), waitsForTheOther),
                Stage.agent("right", Set.of(), waitsForTheOther),
                Stage.agent("join", Set.of("left", "right"), join));

        assertThat(status).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(state.stage("join").output.asBoolean()).isTrue();
    }

    @Test
    void refusesGraphsThatCannotBeOrdered() {
        Agent agent = returning("x");
        assertThatThrownBy(() -> Engine.inDependencyOrder(List.of(
                Stage.agent("a", Set.of("b"), agent), Stage.agent("b", Set.of("a"), agent))))
                .hasMessageContaining("cycle");
        assertThatThrownBy(() -> Engine.inDependencyOrder(List.of(Stage.agent("a", Set.of("missing"), agent))))
                .hasMessageContaining("unknown");
    }

    // ---- retry, fallback, gates ----

    @Test
    void retriesTransientFailures() {
        AtomicInteger calls = new AtomicInteger();

        RunStatus status = run(Stage.agent("a", Set.of(), Agent.of("flaky", context -> {
            if (calls.incrementAndGet() < 3) {
                throw new TransientFailure("busy");
            }
            return "ok";
        })));

        assertThat(status).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(calls).hasValue(3);
    }

    @Test
    void doesNotRetryWhatCannotImprove() {
        AtomicInteger calls = new AtomicInteger();

        RunStatus status = run(Stage.agent("a", Set.of(), Agent.of("broken", context -> {
            calls.incrementAndGet();
            throw new IllegalStateException("wrong input");
        })));

        assertThat(status).isEqualTo(RunStatus.STOPPED);
        assertThat(state.statusReason).contains("wrong input");
        assertThat(calls).hasValue(1);
    }

    @Test
    void usesTheFallbackWhenThePrimaryAgentGivesUp() {
        run(Stage.agent("a", Set.of(), failing("down"), returning("from fallback")));

        assertThat(state.stage("a").output.asText()).isEqualTo("from fallback");
        assertThat(types()).contains(Type.FALLBACK_USED);
    }

    @Test
    void aSlowAgentIsCutOffAndRetried() {
        AtomicInteger calls = new AtomicInteger();

        RunStatus status = run(Stage.agent("a", Set.of(), Agent.of("slow", context -> {
            if (calls.incrementAndGet() == 1) {
                Thread.sleep(60_000);
            }
            return "ok";
        })).timeout(Duration.ofMillis(50)));

        assertThat(status).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(calls).hasValue(2);
    }

    @Test
    void gatesBlockTheStagesBehindThem() {
        AtomicInteger calls = new AtomicInteger();
        Stage blocked = Stage.agent("a", Set.of(), Agent.of("a", context -> calls.incrementAndGet()))
                .entry((context, output) -> Optional.of("not allowed yet"));
        assertThat(run(blocked)).isEqualTo(RunStatus.STOPPED);
        assertThat(calls).hasValue(0);
    }

    @Test
    void anOutputThatFailsTheExitGateIsNotPassedOn() {
        RunStatus status = run(
                Stage.agent("a", Set.of(), returning("bad")).exit((context, output) -> Optional.of("too bad")),
                Stage.agent("b", Set.of("a"), returning("x")));

        assertThat(status).isEqualTo(RunStatus.STOPPED);
        assertThat(state.stage("b").status).isEqualTo(StageStatus.PENDING);
    }

    // ---- rollback and stopping ----

    @Test
    void rollsBackWithFeedbackUntilTheCheckPasses() {
        Stage write = Stage.agent("write", Set.of(), Agent.of("author", context ->
                context.feedback().isEmpty() ? "draft" : "fixed after: " + context.feedback().getLast().message()));
        Stage check = Stage.agent("check", Set.of("write"), Agent.of("checker", context -> {
            if (context.output("write", String.class).equals("draft")) {
                throw new IllegalStateException("test failed");
            }
            return "ok";
        })).rollbackTo(Set.of("write"));

        assertThat(run(write, check)).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(state.stage("write").output.asText()).isEqualTo("fixed after: test failed");
        assertThat(state.rollbacks).isEqualTo(1);
    }

    @Test
    void stopsAfterTheAllowedNumberOfRollbacks() {
        AtomicInteger version = new AtomicInteger();
        Stage write = Stage.agent("write", Set.of(), Agent.of("author", context -> version.incrementAndGet()));
        Stage check = Stage.agent("check", Set.of("write"), failing("still wrong")).rollbackTo(Set.of("write"));

        assertThat(run(write, check)).isEqualTo(RunStatus.STOPPED);
        assertThat(version).hasValue(1 + LIMITS.maxRollbacks());
        assertThat(state.statusReason).contains("after 2 rollbacks");
    }

    @Test
    void stopsWhenARollbackChangesNothing() {
        AtomicInteger checks = new AtomicInteger();
        Stage write = Stage.agent("write", Set.of(), returning("same"));
        Stage check = Stage.agent("check", Set.of("write"), Agent.of("checker", context -> {
            checks.incrementAndGet();
            throw new IllegalStateException("wrong");
        })).rollbackTo(Set.of("write"));

        assertThat(run(write, check)).isEqualTo(RunStatus.STOPPED);
        assertThat(checks).hasValue(1);
    }

    @Test
    void aStopRequestInterruptsRunningWorkAndTheRunCanContinueLater() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        Stage stage = Stage.agent("a", Set.of(), Agent.of("a", context -> {
            if (calls.incrementAndGet() == 1) {
                Files.writeString(directory.resolve(Engine.STOP_FILE), "");
                Thread.sleep(60_000);
            }
            return "ok";
        }));

        assertThat(run(stage)).isEqualTo(RunStatus.STOPPED);
        Files.delete(directory.resolve(Engine.STOP_FILE));
        assertThat(run(stage)).isEqualTo(RunStatus.SUCCEEDED);
    }

    @Test
    void anEndlessPlanHitsTheStageLimit() {
        AtomicInteger number = new AtomicInteger();
        Planner endless = run -> List.of(Stage.agent("stage-" + number.incrementAndGet(), Set.of(), returning("x")));

        assertThat(run(endless)).isEqualTo(RunStatus.STOPPED);
        assertThat(state.statusReason).contains("60 stage runs");
    }

    // ---- people ----

    @Test
    void waitsForApprovalWhileIndependentWorkContinues() {
        Stage approval = approval("approval", "draft");
        assertThat(run(
                Stage.agent("draft", Set.of(), returning("v1")), approval,
                Stage.agent("other", Set.of("draft"), returning("done")),
                Stage.agent("release", Set.of("approval"), returning("released"))))
                .isEqualTo(RunStatus.WAITING_FOR_HUMAN);

        assertThat(state.stage("other").status).isEqualTo(StageStatus.SUCCEEDED);
        assertThat(state.stage("release").status).isEqualTo(StageStatus.PENDING);
    }

    @Test
    void anApprovalIsVoidOnceTheApprovedContentChanges() {
        AtomicReference<String> source = new AtomicReference<>("v1");
        Stage draft = Stage.agent("draft", Set.of(), Agent.of("a", context -> source.get())).external(source::get);
        Stage[] graph = {draft, approval("approval", "draft"),
                Stage.agent("release", Set.of("approval"), returning("released"))};
        run(graph);
        decide("approval", true);
        assertThat(run(graph)).isEqualTo(RunStatus.SUCCEEDED);

        source.set("v2");

        assertThat(run(graph)).isEqualTo(RunStatus.WAITING_FOR_HUMAN);
    }

    @Test
    void aRejectionEndsTheRun() {
        Stage[] graph = {Stage.agent("draft", Set.of(), returning("v1")), approval("approval", "draft")};
        run(graph);
        decide("approval", false);

        assertThat(run(graph)).isEqualTo(RunStatus.REJECTED);
        assertThat(state.statusReason).contains("Rejected by Ann");
    }

    // ---- re-planning ----

    @Test
    void anUpstreamChangeRedoesOnlyWhatDependsOnTheNewValue() {
        AtomicReference<String> input = new AtomicReference<>("1.0");
        AtomicInteger roundedRuns = new AtomicInteger();
        AtomicInteger behindRounded = new AtomicInteger();
        Stage[] graph = {
                Stage.agent("source", Set.of(), Agent.of("a", context -> input.get())).external(input::get),
                Stage.agent("rounded", Set.of("source"), Agent.of("a", context -> {
                    roundedRuns.incrementAndGet();
                    return Math.round(Double.parseDouble(context.output("source", String.class)));
                })),
                Stage.agent("behind", Set.of("rounded"), Agent.of("a", context -> behindRounded.incrementAndGet()))};
        run(graph);

        input.set("1.1"); // rounds to the same number
        assertThat(run(graph)).isEqualTo(RunStatus.SUCCEEDED);

        assertThat(roundedRuns).hasValue(2);
        assertThat(behindRounded).hasValue(1);
    }

    @Test
    void outputsDecideWhichStagesExist() {
        AtomicReference<String> choice = new AtomicReference<>("x");
        Planner planner = run -> {
            List<Stage> stages = new ArrayList<>();
            stages.add(Stage.agent("plan", Set.of(), Agent.of("a", context -> choice.get())).external(choice::get));
            String planned = run.lastOutput("plan", String.class);
            if (planned != null) {
                stages.add(Stage.agent("task-" + planned, Set.of("plan"), returning("done")));
            }
            return stages;
        };
        assertThat(run(planner)).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(state.stages).containsOnlyKeys("plan", "task-x");

        choice.set("y");
        assertThat(run(planner)).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(state.stages).containsOnlyKeys("plan", "task-y");
    }

    // ---- persistence ----

    @Test
    void continuesFromTheSavedStateAfterACrash() {
        AtomicInteger firstRuns = new AtomicInteger();
        Stage[] graph = {
                Stage.agent("first", Set.of(), Agent.of("a", context -> firstRuns.incrementAndGet())),
                Stage.agent("second", Set.of("first"), returning("x"))};
        run(graph);
        RunState saved = RunState.load(directory.resolve(Engine.STATE_FILE));
        saved.stage("second").status = StageStatus.RUNNING; // the process died here

        RunStatus status = new Engine(run -> List.of(graph), saved, directory, audit(), LIMITS).run();

        assertThat(status).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(firstRuns).hasValue(1);
    }

    // ---- helpers ----

    private RunStatus run(Stage... stages) {
        return run(state -> List.of(stages));
    }

    private RunStatus run(Planner planner) {
        return new Engine(planner, state, directory, audit(), LIMITS).run();
    }

    private AuditLog audit() {
        return new AuditLog(directory.resolve("audit.jsonl"), Clock.systemUTC(), event -> { });
    }

    private List<Type> types() {
        return audit().events().stream().map(Event::type).toList();
    }

    private void decide(String checkpoint, boolean approved) {
        state.decisions.put(checkpoint, new Decision(approved, "Ann", "reason", state.stage(checkpoint).inputHash,
                false, Instant.now()));
    }

    private static Stage approval(String id, String reviewed) {
        return Stage.human(id, Set.of(reviewed), state -> Optional.ofNullable(state.decisions.get(id))
                .filter(decision -> decision.approved() && decision.subjectHash().equals(state.stage(id).inputHash))
                .map(Json::tree));
    }

    private static Agent returning(Object value) {
        return Agent.of("returning", context -> value);
    }

    private static Agent failing(String message) {
        return Agent.of("failing", context -> {
            throw new IllegalStateException(message);
        });
    }
}
