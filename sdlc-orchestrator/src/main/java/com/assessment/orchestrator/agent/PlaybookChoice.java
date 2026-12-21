package com.assessment.orchestrator.agent;

import com.assessment.orchestrator.agent.Artifacts.Clarification;
import com.assessment.orchestrator.agent.Artifacts.Option;
import com.assessment.orchestrator.agent.Artifacts.Question;
import com.assessment.orchestrator.agent.Artifacts.Requirement;
import com.assessment.orchestrator.engine.StageContext;
import java.util.Optional;

/** Finds the playbook that the requirement and any answers from a person point to. */
final class PlaybookChoice {

    private PlaybookChoice() {
    }

    static Optional<Playbook> of(StageContext context) {
        Requirement requirement = context.output(StageIds.REQUIREMENT, Requirement.class);
        if (requirement.questions().isEmpty()) {
            return requirement.matchedPlaybooks().size() == 1
                    ? Optional.of(Playbook.load(requirement.matchedPlaybooks().getFirst()))
                    : Optional.empty();
        }
        Question question = requirement.questions().getFirst();
        String choice = context.output(StageIds.CLARIFICATION, Clarification.class).choices().get(question.id());
        return question.options().stream().filter(option -> option.id().equals(choice))
                .map(Option::playbook).map(Playbook::load).findFirst();
    }
}
