package com.assessment.orchestrator.cli;

import com.assessment.orchestrator.agent.Artifacts.ChangeSet;
import com.assessment.orchestrator.agent.Artifacts.Clarification;
import com.assessment.orchestrator.agent.Artifacts.CodebaseReport;
import com.assessment.orchestrator.agent.Artifacts.Design;
import com.assessment.orchestrator.agent.Artifacts.Integration;
import com.assessment.orchestrator.agent.Artifacts.Question;
import com.assessment.orchestrator.agent.Artifacts.Readiness;
import com.assessment.orchestrator.agent.Artifacts.Release;
import com.assessment.orchestrator.agent.Artifacts.Requirement;
import com.assessment.orchestrator.agent.Artifacts.Task;
import com.assessment.orchestrator.agent.Artifacts.WorkPlan;
import com.assessment.orchestrator.agent.StageIds;
import com.assessment.orchestrator.engine.RunState;
import com.assessment.orchestrator.engine.RunState.Decision;
import com.assessment.orchestrator.engine.Stage;
import com.assessment.orchestrator.governance.AuditLog;
import com.assessment.orchestrator.governance.AuditLog.Event;
import com.assessment.orchestrator.governance.AuditLog.Type;
import com.assessment.orchestrator.governance.Metrics;
import java.util.List;
import java.util.Map;

/** The engineering summary of a run, for the person who approves it. */
final class Report {

    private final StringBuilder text = new StringBuilder();

    private Report() {
    }

    static String of(RunState state, List<Stage> graph, AuditLog audit) {
        Report report = new Report();
        report.write(state, graph, audit);
        return report.text.toString();
    }

    private void write(RunState state, List<Stage> graph, AuditLog audit) {
        line("# Run " + state.runId);
        line("");
        line("**Status:** " + state.status + (state.statusReason == null ? "" : " (" + state.statusReason + ")"));
        line("");
        line("**Requirement:** " + state.requirement);

        requirement(state);
        codebase(state.lastOutput(StageIds.CODEBASE, CodebaseReport.class));
        plan(state.lastOutput(StageIds.WORK_PLAN, WorkPlan.class));
        graph(graph, state);
        design(state.lastOutput(StageIds.DESIGN, Design.class));
        artifacts(state);
        validation(state);
        approvals(state);
        problems(audit.events());
        metrics(Metrics.from(audit.events()), audit, state);
    }

    private void requirement(RunState state) {
        Requirement requirement = state.lastOutput(StageIds.REQUIREMENT, Requirement.class);
        if (requirement == null) {
            return;
        }
        line("\n## Requirement understanding\n");
        line("- Kind: " + requirement.kind());
        line("- Engineering problem: " + requirement.problem());
        Clarification answers = state.lastOutput(StageIds.CLARIFICATION, Clarification.class);
        for (Question question : requirement.questions()) {
            line("- Open question: " + question.text() + " " + question.because());
            question.options().forEach(option -> line("  - `" + option.id() + "`: " + option.meaning()));
            if (answers != null) {
                line("  - **Answer:** `" + answers.choices().get(question.id()) + "` by "
                        + answers.answeredBy().get(question.id()));
            }
        }
    }

    private void codebase(CodebaseReport report) {
        if (report == null) {
            return;
        }
        line("\n## Impact on the codebase\n");
        line(report.sourceFiles() + " source files analysed, " + report.endpoints().size() + " endpoints.\n");
        line("| Component | Why |\n|---|---|");
        report.impacts().forEach(impact -> line("| `" + impact.component() + "` | " + impact.reason() + " |"));
    }

    private void plan(WorkPlan plan) {
        if (plan == null) {
            return;
        }
        line("\n## Work plan\n");
        line("Goal: " + plan.goal() + "\n");
        line("| Task | Role | Depends on |\n|---|---|---|");
        for (Task task : plan.tasks()) {
            line("| " + task.title() + " | " + task.role() + " | "
                    + (task.dependsOn().isEmpty() ? "design approval" : String.join(", ", task.dependsOn())) + " |");
        }
        bullets("Assumptions", plan.assumptions());
        bullets("Out of scope", plan.outOfScope());
    }

    private void graph(List<Stage> graph, RunState state) {
        line("\n## Executed graph\n");
        line("```mermaid\nflowchart TD");
        for (Stage stage : graph) {
            String label = stage.id() + "<br/>" + state.stage(stage.id()).status;
            line("  " + node(stage.id()) + (stage.isHuman() ? "{{\"" + label + "\"}}" : "[\"" + label + "\"]"));
        }
        for (Stage stage : graph) {
            stage.dependsOn().stream().sorted().forEach(from -> line("  " + node(from) + " --> " + node(stage.id())));
        }
        line("```\n\nHexagons are human checkpoints.");
    }

    private void design(Design design) {
        if (design == null) {
            return;
        }
        line("\n## Design\n");
        line(design.summary());
        bullets("API changes", design.apiChanges());
        line("\n| Decision | Because | Rejected |\n|---|---|---|");
        design.decisions().forEach(d -> line("| " + d.decision() + " | " + d.because() + " | " + d.rejected() + " |"));
        line("\n| Risk | Mitigation |\n|---|---|");
        design.risks().forEach(risk -> line("| " + risk.risk() + " | " + risk.mitigation() + " |"));
    }

    private void artifacts(RunState state) {
        Integration integration = state.lastOutput(StageIds.INTEGRATION, Integration.class);
        if (integration == null) {
            return;
        }
        line("\n## Artifacts\n");
        integration.changedFiles().forEach(file -> line("- `" + file + "`"));
        line("\n" + integration.linesChanged() + " changed lines. Authors:\n");
        for (Task task : state.lastOutput(StageIds.WORK_PLAN, WorkPlan.class).tasks()) {
            ChangeSet change = state.lastOutput(StageIds.task(task.id()), ChangeSet.class);
            if (change != null) {
                line("- " + task.title() + ", by `" + state.stage(StageIds.task(task.id())).producedBy + "`: "
                        + change.rationale());
            }
        }
        Release release = state.lastOutput(StageIds.RELEASE, Release.class);
        if (release != null) {
            line("\nApply: `" + release.applyWith() + "`\n\nUndo: `" + release.undoWith() + "`");
        }
    }

    private void validation(RunState state) {
        Readiness readiness = state.lastOutput(StageIds.READINESS, Readiness.class);
        if (readiness == null) {
            return;
        }
        line("\n## Validation\n");
        line("| Check | Result | Evidence |\n|---|---|---|");
        readiness.checks().forEach(check ->
                line("| " + check.name() + " | " + (check.passed() ? "pass" : "FAIL") + " | " + check.evidence() + " |"));
    }

    private void approvals(RunState state) {
        line("\n## Human decisions\n");
        if (state.decisions.isEmpty()) {
            line("None yet.");
            return;
        }
        line("| Checkpoint | Decision | By | Reviewed content |\n|---|---|---|---|");
        for (Map.Entry<String, Decision> entry : state.decisions.entrySet()) {
            Decision decision = entry.getValue();
            line("| " + entry.getKey() + " | " + (decision.approved() ? "approved" : "rejected") + " | " + decision.by()
                    + (decision.automatic() ? " (automatic)" : "") + " | `" + decision.subjectHash().substring(0, 12)
                    + "` |");
        }
    }

    private void problems(List<Event> events) {
        List<Event> problems = events.stream().filter(event -> switch (event.type()) {
            case ATTEMPT_FAILED, FALLBACK_USED, ROLLED_BACK, INVALIDATED, SAFE_STOP -> true;
            case PLANNED -> !event.details().get("removed").isEmpty();
            default -> false;
        }).toList();
        if (problems.isEmpty()) {
            return;
        }
        line("\n## Problems and how the run reacted\n");
        line("| # | Event | Stage | Details |\n|---|---|---|---|");
        for (Event event : problems) {
            String details = event.type() == Type.PLANNED
                    ? "removed " + event.details().get("removed") + "; added " + event.details().get("added")
                    : String.join("; ", event.details().entrySet().stream()
                            .map(e -> e.getKey() + ": " + e.getValue().replace("|", "\\|")).toList());
            line("| " + event.sequence() + " | " + event.type() + " | " + (event.stage() == null ? "" : event.stage())
                    + " | " + details + " |");
        }
    }

    private void metrics(Metrics metrics, AuditLog audit, RunState state) {
        line("\n## Reliability\n");
        line("| Measure | Value |\n|---|---|");
        line("| Stage success rate | " + Math.round(metrics.stageSuccessRate() * 100) + "% ("
                + metrics.stagesSucceeded() + " of " + (metrics.stagesSucceeded() + metrics.stagesFailed()) + ") |");
        line("| Retries / fallbacks / rollbacks | " + metrics.retries() + " / " + metrics.fallbacks() + " / "
                + metrics.rollbacks() + " |");
        line("| Stages redone because inputs changed | " + metrics.invalidations() + " |");
        line("| Mean time to recover | " + (metrics.meanTimeToRecoverMs() == null ? "no failure to recover from"
                : seconds(metrics.meanTimeToRecoverMs())) + " |");
        line("| End to end | " + seconds(metrics.endToEndMs()) + ", of which waiting for people "
                + seconds(metrics.waitingForHumanMs()) + " |");
        line("| Audit log | " + audit.verify(state.auditHead).orElse(audit.events().size() + " events, intact") + " |");
    }

    private void bullets(String title, List<String> items) {
        if (!items.isEmpty()) {
            line("\n" + title + ":\n");
            items.forEach(item -> line("- " + item));
        }
    }

    private void line(String line) {
        text.append(line).append('\n');
    }

    private static String node(String stageId) {
        return stageId.replaceAll("[^A-Za-z0-9]", "_");
    }

    private static String seconds(long ms) {
        return String.format(java.util.Locale.ROOT, "%.1f s", ms / 1000.0);
    }
}
