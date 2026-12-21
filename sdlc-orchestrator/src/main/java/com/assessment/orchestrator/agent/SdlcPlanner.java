package com.assessment.orchestrator.agent;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.assessment.orchestrator.agent.Artifacts.ChangeSet;
import com.assessment.orchestrator.agent.Artifacts.Clarification;
import com.assessment.orchestrator.agent.Artifacts.PolicyReport;
import com.assessment.orchestrator.agent.Artifacts.Question;
import com.assessment.orchestrator.agent.Artifacts.Readiness;
import com.assessment.orchestrator.agent.Artifacts.Requirement;
import com.assessment.orchestrator.agent.Artifacts.Task;
import com.assessment.orchestrator.agent.Artifacts.WorkPlan;
import com.assessment.orchestrator.engine.Agent;
import com.assessment.orchestrator.engine.Engine;
import com.assessment.orchestrator.engine.Gate;
import com.assessment.orchestrator.engine.Json;
import com.assessment.orchestrator.engine.RunState;
import com.assessment.orchestrator.engine.RunState.Answer;
import com.assessment.orchestrator.engine.RunState.Decision;
import com.assessment.orchestrator.engine.Stage;
import com.assessment.orchestrator.engine.TransientFailure;
import com.assessment.orchestrator.governance.ChangePolicy;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Describes the software delivery lifecycle as a graph. The graph depends on results so far: a
 * clarification stage exists only for ambiguous requirements, and the task stages come from the work
 * plan.
 */
public final class SdlcPlanner implements Engine.Planner {

    private final SourceTree source;
    private final Path runDirectory;
    private final Integrator integrator;
    private final Agent testRunner;
    private final Map<String, Integer> remainingFaults;

    public SdlcPlanner(SourceTree source, Path runDirectory, Map<String, Integer> faults) {
        this(source, runDirectory, faults, new TestRunner(runDirectory.resolve("workspace")));
    }

    SdlcPlanner(SourceTree source, Path runDirectory, Map<String, Integer> faults, Agent testRunner) {
        this.source = source;
        this.runDirectory = runDirectory;
        this.integrator = new Integrator(source, runDirectory.resolve("workspace"));
        this.testRunner = testRunner;
        this.remainingFaults = new ConcurrentHashMap<>(faults);
    }

    @Override
    public List<Stage> plan(RunState state) {
        List<Stage> stages = new ArrayList<>();
        stages.add(agent(StageIds.REQUIREMENT, Set.of(), new RequirementAnalyst()));

        Requirement requirement = state.lastOutput(StageIds.REQUIREMENT, Requirement.class);
        Set<String> understood = Set.of(StageIds.REQUIREMENT);
        if (requirement != null && !requirement.questions().isEmpty()) {
            stages.add(Stage.human(StageIds.CLARIFICATION, understood, run -> clarification(run, requirement))
                    // A changed answer counts as changed input, which redoes everything built on the old one.
                    .external(() -> Json.write(choices(state))));
            understood = Set.of(StageIds.REQUIREMENT, StageIds.CLARIFICATION);
        }

        stages.add(agent(StageIds.CODEBASE, understood, new CodebaseAnalyst(source)).external(source::fingerprint));
        stages.add(agent(StageIds.WORK_PLAN, with(understood, StageIds.CODEBASE),
                Agent.of("planner", Planning::workPlan)));
        stages.add(agent(StageIds.DESIGN, with(understood, StageIds.CODEBASE, StageIds.WORK_PLAN),
                Agent.of("designer", Planning::design)));
        stages.add(approval(StageIds.DESIGN_APPROVAL, StageIds.WORK_PLAN, StageIds.DESIGN));

        WorkPlan plan = state.lastOutput(StageIds.WORK_PLAN, WorkPlan.class);
        List<Task> tasks = plan == null ? List.of() : plan.tasks();
        Set<String> taskStages = tasks.stream().map(task -> StageIds.task(task.id()))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        for (Task task : tasks) {
            Set<String> dependsOn = new LinkedHashSet<>(Set.of(StageIds.DESIGN_APPROVAL));
            task.dependsOn().forEach(id -> dependsOn.add(StageIds.task(id)));
            stages.add(agent(StageIds.task(task.id()), dependsOn, authors(task, plan, state))
                    .exit((context, output) ->
                            ChangePolicy.outsideScope(task.role(), Json.as(output, ChangeSet.class))));
        }

        stages.add(agent(StageIds.INTEGRATION, with(taskStages, StageIds.DESIGN_APPROVAL), integrator)
                .rollbackTo(taskStages));
        stages.add(agent(StageIds.TESTS, Set.of(StageIds.INTEGRATION), testRunner)
                .timeout(Duration.ofMinutes(10)).rollbackTo(taskStages));
        stages.add(agent(StageIds.POLICY, Set.of(StageIds.INTEGRATION),
                Agent.of("policy-reviewer", ReleaseManager::reviewPolicy))
                .exit(Gate.on(PolicyReport.class, report -> report.violations().stream().findFirst()
                        .map(v -> v.rule() + (v.path() == null ? "" : " in " + v.path()) + ": " + v.detail())))
                .rollbackTo(taskStages));
        stages.add(agent(StageIds.READINESS, Set.of(StageIds.TESTS, StageIds.POLICY),
                Agent.of("release-manager", ReleaseManager::checkReadiness))
                .exit(Gate.on(Readiness.class, readiness -> readiness.checks().stream().filter(check -> !check.passed())
                        .findFirst().map(check -> "Not proven: " + check.name())))
                .rollbackTo(taskStages));
        stages.add(approval(StageIds.RELEASE_APPROVAL, StageIds.INTEGRATION, StageIds.READINESS));
        stages.add(agent(StageIds.RELEASE, Set.of(StageIds.RELEASE_APPROVAL, StageIds.INTEGRATION),
                Agent.of("release-manager", context -> ReleaseManager.release(context, integrator, source,
                        runDirectory)))
                .entry((context, none) -> context.has(StageIds.RELEASE_APPROVAL)
                        ? Optional.empty() : Optional.of("no release approval")));
        return stages;
    }

    private Agent[] authors(Task task, WorkPlan plan, RunState state) {
        PlaybookAuthor playbook = new PlaybookAuthor(task);
        if (!"claude".equals(state.options.author())) {
            return new Agent[] {playbook};
        }
        Agent claude = Agent.of("claude-author", context ->
                new ClaudeAuthor(task, source, AnthropicOkHttpClient.fromEnv()).execute(context));
        return plan.playbook() == null ? new Agent[] {claude} : new Agent[] {claude, playbook};
    }

    // ---- human stages ----

    private static Map<String, String> choices(RunState state) {
        Map<String, String> choices = new TreeMap<>();
        state.answers.forEach((question, answer) -> choices.put(question, answer.choice()));
        return choices;
    }

    private static Optional<JsonNode> clarification(RunState state, Requirement requirement) {
        Map<String, String> choices = new TreeMap<>();
        Map<String, String> answeredBy = new TreeMap<>();
        for (Question question : requirement.questions()) {
            Answer answer = state.answers.get(question.id());
            if (answer == null && state.options.autoApprover() != null) {
                answer = new Answer(question.recommended(), state.options.autoApprover(), true);
            }
            if (answer == null) {
                return Optional.empty();
            }
            choices.put(question.id(), answer.choice());
            answeredBy.put(question.id(), answer.by() + (answer.automatic() ? " (automatic default)" : ""));
        }
        return Optional.of(Json.tree(new Clarification(choices, answeredBy)));
    }

    /** An approval counts only for the exact content it was given for. */
    private static Stage approval(String id, String... reviewed) {
        return Stage.human(id, Set.of(reviewed), state -> {
            String subject = state.stage(id).inputHash;
            Decision decision = state.decisions.get(id);
            if (decision == null && state.options.autoApprover() != null
                    || decision != null && decision.automatic() && !decision.subjectHash().equals(subject)) {
                decision = new Decision(true, state.options.autoApprover(), "unattended demo run", subject, true,
                        Instant.now());
                state.decisions.put(id, decision);
            }
            return decision != null && decision.approved() && decision.subjectHash().equals(subject)
                    ? Optional.of(Json.tree(decision)) : Optional.empty();
        });
    }

    // ---- helpers ----

    private Stage agent(String id, Set<String> dependsOn, Agent... agents) {
        Agent[] wrapped = new Agent[agents.length];
        for (int i = 0; i < agents.length; i++) {
            wrapped[i] = withFaults(id, agents[i]);
        }
        return Stage.agent(id, dependsOn, wrapped);
    }

    /** Lets a demo or a test make the first attempts of a stage fail as if a service were down. */
    private Agent withFaults(String stageId, Agent agent) {
        if (!remainingFaults.containsKey(stageId)) {
            return agent;
        }
        return Agent.of(agent.name(), context -> {
            if (remainingFaults.merge(stageId, -1, Integer::sum) >= 0) {
                throw new TransientFailure("Injected fault");
            }
            return agent.execute(context);
        });
    }

    private static Set<String> with(Set<String> first, String... more) {
        Set<String> all = new LinkedHashSet<>(first);
        all.addAll(List.of(more));
        return all;
    }
}
