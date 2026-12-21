package com.assessment.orchestrator.agent;

import com.assessment.orchestrator.agent.Artifacts.CodebaseReport;
import com.assessment.orchestrator.agent.Artifacts.Design;
import com.assessment.orchestrator.agent.Artifacts.DesignDecision;
import com.assessment.orchestrator.agent.Artifacts.Impact;
import com.assessment.orchestrator.agent.Artifacts.Requirement;
import com.assessment.orchestrator.agent.Artifacts.Risk;
import com.assessment.orchestrator.agent.Artifacts.Role;
import com.assessment.orchestrator.agent.Artifacts.Task;
import com.assessment.orchestrator.agent.Artifacts.WorkPlan;
import com.assessment.orchestrator.engine.StageContext;
import java.util.List;
import java.util.stream.Stream;

/** The planner and designer agents. */
public final class Planning {

    private Planning() {
    }

    public static WorkPlan workPlan(StageContext context) {
        return PlaybookChoice.of(context)
                .map(playbook -> new WorkPlan(playbook.id(), playbook.goal(),
                        playbook.tasks().stream()
                                .map(task -> new Task(task.id(), task.role(), task.title(), task.dependsOn())).toList(),
                        playbook.acceptanceCriteria(), playbook.assumptions(), playbook.outOfScope()))
                .orElseGet(() -> new WorkPlan(null, context.output(StageIds.REQUIREMENT, Requirement.class).problem(),
                        List.of(new Task("implement", Role.IMPLEMENT, "Implement the requirement", List.of()),
                                new Task("test", Role.TEST, "Write tests for the requirement", List.of()),
                                new Task("document", Role.DOCUMENT, "Document the change", List.of())),
                        List.of(), List.of("No playbook covers this, so a person has to judge the acceptance criteria"),
                        List.of()));
    }

    public static Design design(StageContext context) {
        List<String> impacted = context.output(StageIds.CODEBASE, CodebaseReport.class).impacts().stream()
                .map(Impact::path).toList();
        return PlaybookChoice.of(context).map(playbook -> {
            Design design = playbook.design();
            Stream<String> created = playbook.tasks().stream().filter(task -> task.role() == Role.IMPLEMENT)
                    .flatMap(task -> task.drafts().getLast().newFiles().keySet().stream());
            return new Design(design.summary(), design.apiChanges(),
                    Stream.concat(created, impacted.stream()).distinct().sorted().toList(),
                    design.decisions(), design.risks());
        }).orElseGet(() -> new Design("Extend the impacted components: " + String.join(", ", impacted),
                List.of("To be derived by the implementing agent"), impacted,
                List.of(new DesignDecision("Keep the change inside the impacted components",
                        "Smallest reviewable change", "A new module")),
                List.of(new Risk("The implementation comes from a language model",
                        "Tests, policy review and two human approvals before release"))));
    }
}
