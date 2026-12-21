package com.assessment.orchestrator.agent;

import com.assessment.orchestrator.agent.Artifacts.Question;
import com.assessment.orchestrator.agent.Artifacts.Requirement;
import com.assessment.orchestrator.engine.Agent;
import com.assessment.orchestrator.engine.Json;
import com.assessment.orchestrator.engine.StageContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Turns free text into an engineering problem. Words such as "safer" that allow several quite
 * different solutions become questions for a person instead of a silent guess.
 */
public final class RequirementAnalyst implements Agent {

    public static final String OPEN_ENDED = "open-ended";

    /** @param triggers vague words, matched as whole words */
    private record AmbiguityRule(List<String> triggers, Question question) {
    }

    private record Catalog(List<String> playbooks, List<AmbiguityRule> ambiguities) {
    }

    private final Catalog catalog;

    public RequirementAnalyst() {
        try {
            catalog = Json.MAPPER.readValue(Playbook.resource("catalog.json"), Catalog.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Broken playbook catalog", e);
        }
    }

    @Override
    public String name() {
        return "requirement-analyst";
    }

    @Override
    public Requirement execute(StageContext context) {
        String text = context.requirement().strip();
        List<Playbook> matches = catalog.playbooks().stream()
                .map(Playbook::load).filter(playbook -> playbook.matches(text)).toList();
        if (matches.size() == 1) {
            Playbook match = matches.getFirst();
            return new Requirement(text, match.kind(), match.goal(), List.of(match.id()), List.of());
        }
        List<Question> questions = catalog.ambiguities().stream()
                .filter(rule -> rule.triggers().stream().anyMatch(word -> containsWord(text, word)))
                .map(AmbiguityRule::question).limit(1).toList();
        if (!questions.isEmpty()) {
            return new Requirement(text, "ambiguous", "To be settled by a person: " + questions.getFirst().text(),
                    List.of(), questions);
        }
        return new Requirement(text, OPEN_ENDED, text, matches.stream().map(Playbook::id).toList(), List.of());
    }

    private static boolean containsWord(String text, String word) {
        return Pattern.compile("\\b" + Pattern.quote(word) + "\\b", Pattern.CASE_INSENSITIVE).matcher(text).find();
    }
}
