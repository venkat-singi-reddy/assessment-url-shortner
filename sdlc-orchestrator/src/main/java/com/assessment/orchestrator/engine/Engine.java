package com.assessment.orchestrator.engine;

import com.assessment.orchestrator.engine.RunState.RunStatus;
import com.assessment.orchestrator.engine.RunState.StageState;
import com.assessment.orchestrator.engine.RunState.StageStatus;
import com.assessment.orchestrator.engine.StageContext.Feedback;
import com.assessment.orchestrator.governance.AuditLog;
import com.assessment.orchestrator.governance.AuditLog.Type;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs a dependency graph of agent and human stages.
 *
 * <p>The graph is not fixed: the {@link Planner} is asked again after every stage, so what a stage
 * produces can add, remove or replace later stages. A finished stage remembers the hash of its
 * inputs. When an upstream output changes, stages built on the old value are redone, and stages whose
 * inputs turn out the same are kept. Human approvals follow the same rule, so nobody's approval
 * carries over to content they did not see.
 *
 * <p>Agents run in parallel on worker threads. All state changes happen on the calling thread.
 */
public final class Engine {

    @FunctionalInterface
    public interface Planner {
        List<Stage> plan(RunState state);
    }

    /** Upper bounds that hold however badly the agents behave. */
    public record Limits(int maxRollbacks, int maxStageRuns, Duration firstRetryDelay) {
        public static final Limits DEFAULT = new Limits(2, 60, Duration.ofMillis(500));
    }

    public static final String STATE_FILE = "state.json";
    public static final String STOP_FILE = "STOP";

    private record Outcome(String stageId, String inputHash, JsonNode output, String agent, String error) {
    }

    private final Planner planner;
    private final RunState state;
    private final Path directory;
    private final AuditLog audit;
    private final Limits limits;

    private final Map<String, Future<Outcome>> running = new HashMap<>();
    private Map<String, Stage> graph = new LinkedHashMap<>();
    private int stageRuns;

    public Engine(Planner planner, RunState state, Path directory, AuditLog audit, Limits limits) {
        this.planner = planner;
        this.state = state;
        this.directory = directory;
        this.audit = audit;
        this.limits = limits;
    }

    /** Runs until the work is done, a person is needed, or the run has to stop. */
    public RunStatus run() {
        recoverInterruptedStages();
        // Starting again is a person's decision, so stages that had given up get another chance.
        state.stages.values().stream().filter(stage -> stage.status == StageStatus.FAILED).forEach(stage -> {
            stage.status = StageStatus.PENDING;
            stage.failedInputHash = null;
        });
        state.status = RunStatus.RUNNING;
        state.statusReason = null;
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletionService<Outcome> completions = new ExecutorCompletionService<>(workers);
            try {
                while (state.status == RunStatus.RUNNING) {
                    if (Files.exists(directory.resolve(STOP_FILE))) {
                        safeStop("Stop requested by a person");
                        break;
                    }
                    replan();
                    invalidateOutdated();
                    boolean humanDecided = startReady(completions);
                    save();
                    if (state.status != RunStatus.RUNNING) {
                        break;
                    }
                    if (humanDecided) {
                        continue; // the decision may outdate or add stages, so look at the graph again
                    }
                    if (running.isEmpty()) {
                        finishOrWait();
                        break;
                    }
                    Future<Outcome> done = completions.poll(200, TimeUnit.MILLISECONDS);
                    if (done != null) {
                        complete(done.get());
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                safeStop("Interrupted");
            } catch (ExecutionException e) {
                safeStop("Internal error: " + e.getCause());
            } finally {
                running.values().forEach(future -> future.cancel(true));
                workers.shutdownNow();
            }
        }
        recoverInterruptedStages();
        save();
        return state.status;
    }

    private void recoverInterruptedStages() {
        running.clear();
        state.stages.values().stream()
                .filter(stage -> stage.status == StageStatus.RUNNING)
                .forEach(stage -> stage.status = StageStatus.PENDING);
    }

    // ---- planning ----

    private void replan() {
        Map<String, Stage> planned = new LinkedHashMap<>();
        for (Stage stage : inDependencyOrder(planner.plan(state))) {
            planned.put(stage.id(), stage);
        }
        Set<String> before = Set.copyOf(state.stages.keySet());
        if (!before.equals(planned.keySet())) {
            Set<String> added = new TreeSet<>(planned.keySet());
            added.removeAll(before);
            Set<String> removed = new TreeSet<>(before);
            removed.removeAll(planned.keySet());
            if (!removed.isEmpty()) {
                // The work items changed, so criticism of the old ones no longer applies.
                state.feedback.clear();
            }
            for (String id : removed) {
                Future<Outcome> obsolete = running.remove(id);
                if (obsolete != null) {
                    obsolete.cancel(true);
                }
                state.stages.remove(id);
            }
            Map<String, StageState> ordered = new LinkedHashMap<>();
            planned.keySet().forEach(id -> ordered.put(id, state.stage(id)));
            state.stages = ordered;
            audit.append("engine", Type.PLANNED, null,
                    Map.of("added", String.join(",", added), "removed", String.join(",", removed)));
        }
        graph = planned;
    }

    static List<Stage> inDependencyOrder(List<Stage> stages) {
        Map<String, Stage> remaining = new LinkedHashMap<>();
        for (Stage stage : stages) {
            if (remaining.put(stage.id(), stage) != null) {
                throw new IllegalArgumentException("Duplicate stage " + stage.id());
            }
        }
        Set<String> known = Set.copyOf(remaining.keySet());
        List<Stage> ordered = new ArrayList<>();
        Set<String> placed = new HashSet<>();
        while (!remaining.isEmpty()) {
            List<Stage> next = remaining.values().stream()
                    .filter(stage -> placed.containsAll(stage.dependsOn())).toList();
            if (next.isEmpty()) {
                for (Stage stage : remaining.values()) {
                    if (!known.containsAll(stage.dependsOn())) {
                        throw new IllegalArgumentException("Stage " + stage.id() + " depends on an unknown stage");
                    }
                }
                throw new IllegalArgumentException("Dependency cycle among " + remaining.keySet());
            }
            for (Stage stage : next) {
                ordered.add(stage);
                placed.add(stage.id());
                remaining.remove(stage.id());
            }
        }
        return ordered;
    }

    private void invalidateOutdated() {
        Set<String> settled = new HashSet<>();
        for (Stage stage : graph.values()) {
            if (!settled.containsAll(stage.dependsOn())) {
                continue;
            }
            StageState current = state.stage(stage.id());
            boolean decided = current.status == StageStatus.SUCCEEDED
                    || current.status == StageStatus.WAITING_FOR_HUMAN;
            if (decided && !inputHash(stage).equals(current.inputHash)) {
                current.status = StageStatus.PENDING;
                audit.append("engine", Type.INVALIDATED, stage.id(), Map.of("reason", "upstream output changed"));
            }
            if (current.status == StageStatus.SUCCEEDED) {
                settled.add(stage.id());
            }
        }
    }

    /** A stage is settled when it and everything before it succeeded with current inputs. */
    private Set<String> settledStages() {
        Set<String> settled = new HashSet<>();
        for (Stage stage : graph.values()) {
            if (state.stage(stage.id()).status == StageStatus.SUCCEEDED && settled.containsAll(stage.dependsOn())) {
                settled.add(stage.id());
            }
        }
        return settled;
    }

    private String inputHash(Stage stage) {
        Map<String, String> inputs = new TreeMap<>();
        stage.dependsOn().forEach(id -> inputs.put(id, Json.hash(state.stage(id).output)));
        inputs.put("(external)", stage.external().get());
        return Json.hash(inputs);
    }

    // ---- execution ----

    /** @return true as soon as a human stage has a decision */
    private boolean startReady(CompletionService<Outcome> completions) {
        Set<String> settled = settledStages();
        for (Stage stage : graph.values()) {
            StageState current = state.stage(stage.id());
            boolean startable = current.status == StageStatus.PENDING
                    || current.status == StageStatus.WAITING_FOR_HUMAN;
            if (!startable || !settled.containsAll(stage.dependsOn()) || running.containsKey(stage.id())) {
                continue;
            }
            String inputHash = inputHash(stage);
            if (inputHash.equals(current.failedInputHash)) {
                safeStop("Stage " + stage.id() + " failed before with the same input, so a new try cannot help");
                return false;
            }
            current.inputHash = inputHash;
            if (stage.isHuman()) {
                askHuman(stage, current);
                if (state.status != RunStatus.RUNNING) {
                    return false;
                }
                if (current.status == StageStatus.SUCCEEDED) {
                    return true;
                }
                continue;
            }
            if (++stageRuns > limits.maxStageRuns()) {
                safeStop("More than " + limits.maxStageRuns() + " stage runs");
                return false;
            }
            current.status = StageStatus.RUNNING;
            StageContext context = contextFor(stage, settled);
            running.put(stage.id(), completions.submit(() -> attempt(stage, context, inputHash)));
        }
        return false;
    }

    private StageContext contextFor(Stage stage, Set<String> settled) {
        Map<String, JsonNode> outputs = new HashMap<>();
        settled.forEach(id -> outputs.put(id, state.stage(id).output));
        return new StageContext(stage.id(), state.requirement, Map.copyOf(outputs), List.copyOf(state.feedback));
    }

    private void askHuman(Stage stage, StageState current) {
        Optional<JsonNode> decision = stage.human().apply(state);
        if (decision.isPresent()) {
            current.output = decision.get();
            current.producedBy = "human";
            current.status = StageStatus.SUCCEEDED;
            audit.append("engine", Type.STAGE_SUCCEEDED, stage.id(), Map.of(
                    "output", Json.hash(current.output), "decision", Json.write(current.output)));
            return;
        }
        RunState.Decision recorded = state.decisions.get(stage.id());
        if (recorded != null && !recorded.approved() && recorded.subjectHash().equals(current.inputHash)) {
            fail(stage, current, "Rejected by " + recorded.by() + ": " + recorded.reason());
        } else if (current.status != StageStatus.WAITING_FOR_HUMAN) {
            current.status = StageStatus.WAITING_FOR_HUMAN;
            audit.append("engine", Type.WAITING_FOR_HUMAN, stage.id(), Map.of("subject", current.inputHash));
        }
    }

    /** Runs on a worker thread: primary agent with retries, then each fallback with retries. */
    private Outcome attempt(Stage stage, StageContext context, String inputHash) throws InterruptedException {
        audit.append(stage.agents().getFirst().name(), Type.STAGE_STARTED, stage.id(), Map.of("input", inputHash));
        Optional<String> blocked = stage.entry().check(context, null);
        if (blocked.isPresent()) {
            return new Outcome(stage.id(), inputHash, null, null, "Entry gate: " + blocked.get());
        }
        String error = null;
        for (int i = 0; i < stage.agents().size(); i++) {
            Agent agent = stage.agents().get(i);
            if (i > 0) {
                audit.append("engine", Type.FALLBACK_USED, stage.id(), Map.of("agent", agent.name()));
            }
            for (int attempt = 1; attempt <= stage.maxAttempts(); attempt++) {
                boolean retryable;
                try {
                    JsonNode output = Json.tree(callWithTimeout(agent, context, stage.timeout()));
                    Optional<String> problem = stage.exit().check(context, output);
                    if (problem.isEmpty()) {
                        return new Outcome(stage.id(), inputHash, output, agent.name(), null);
                    }
                    error = "Exit gate: " + problem.get();
                    retryable = false;
                } catch (TransientFailure e) {
                    error = e.getMessage();
                    retryable = true;
                } catch (InterruptedException e) {
                    throw e;
                } catch (Exception e) {
                    error = e.getMessage() == null ? e.toString() : e.getMessage();
                    retryable = false;
                }
                boolean again = retryable && attempt < stage.maxAttempts();
                audit.append(agent.name(), Type.ATTEMPT_FAILED, stage.id(), Map.of(
                        "attempt", String.valueOf(attempt), "error", firstLine(error), "retry", String.valueOf(again)));
                if (!again) {
                    break;
                }
                Thread.sleep(limits.firstRetryDelay().multipliedBy(1L << (attempt - 1)));
            }
        }
        return new Outcome(stage.id(), inputHash, null, null, error);
    }

    private static Object callWithTimeout(Agent agent, StageContext context, Duration timeout) throws Exception {
        try (ExecutorService call = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<Object> result = call.submit(() -> agent.execute(context));
            try {
                return result.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                throw new TransientFailure(agent.name() + " took longer than " + timeout, e);
            } catch (ExecutionException e) {
                throw e.getCause() instanceof Exception cause ? cause : e;
            } finally {
                result.cancel(true);
            }
        }
    }

    // ---- results ----

    private void complete(Outcome outcome) {
        if (running.remove(outcome.stageId()) == null) {
            return; // the stage was removed from the plan while it ran
        }
        Stage stage = graph.get(outcome.stageId());
        StageState current = state.stage(outcome.stageId());
        if (!settledStages().containsAll(stage.dependsOn()) || !outcome.inputHash().equals(inputHash(stage))) {
            current.status = StageStatus.PENDING;
            audit.append("engine", Type.INVALIDATED, stage.id(), Map.of("reason", "inputs changed while it ran"));
        } else if (outcome.error() == null) {
            current.output = outcome.output();
            current.producedBy = outcome.agent();
            current.error = null;
            current.status = StageStatus.SUCCEEDED;
            audit.append(outcome.agent(), Type.STAGE_SUCCEEDED, stage.id(),
                    Map.of("output", Json.hash(outcome.output())));
        } else {
            fail(stage, current, outcome.error());
        }
    }

    private void fail(Stage stage, StageState current, String error) {
        current.status = StageStatus.FAILED;
        current.error = error;
        current.failedInputHash = current.inputHash;
        audit.append("engine", Type.STAGE_FAILED, stage.id(), Map.of("error", firstLine(error)));

        if (stage.rollbackTo().isEmpty()) {
            if (stage.isHuman()) {
                state.status = RunStatus.REJECTED;
                state.statusReason = error;
                audit.append("engine", Type.RUN_FINISHED, null, Map.of("status", "REJECTED"));
            } else {
                safeStop("Stage " + stage.id() + " failed: " + firstLine(error));
            }
            return;
        }
        if (state.rollbacks >= limits.maxRollbacks()) {
            safeStop("Stage " + stage.id() + " still fails after " + state.rollbacks + " rollbacks");
            return;
        }
        state.rollbacks++;
        state.feedback.add(new Feedback(stage.id(), error));
        stage.rollbackTo().forEach(id -> state.stage(id).status = StageStatus.PENDING);
        current.status = StageStatus.PENDING;
        audit.append("engine", Type.ROLLED_BACK, stage.id(),
                Map.of("redo", String.join(",", new TreeSet<>(stage.rollbackTo()))));
    }

    private void safeStop(String reason) {
        state.status = RunStatus.STOPPED;
        state.statusReason = reason;
        audit.append("engine", Type.SAFE_STOP, null, Map.of("reason", reason));
    }

    private void finishOrWait() {
        if (settledStages().size() == graph.size()) {
            state.status = RunStatus.SUCCEEDED;
            audit.append("engine", Type.RUN_FINISHED, null, Map.of("status", "SUCCEEDED"));
        } else if (state.stages.values().stream().anyMatch(s -> s.status == StageStatus.WAITING_FOR_HUMAN)) {
            state.status = RunStatus.WAITING_FOR_HUMAN;
        } else {
            safeStop("No stage can run");
        }
    }

    private void save() {
        state.auditHead = audit.head();
        state.save(directory.resolve(STATE_FILE));
    }

    static String firstLine(String text) {
        String line = text == null ? "unknown" : text.lines().findFirst().orElse("");
        return line.length() > 300 ? line.substring(0, 300) + "…" : line;
    }
}
