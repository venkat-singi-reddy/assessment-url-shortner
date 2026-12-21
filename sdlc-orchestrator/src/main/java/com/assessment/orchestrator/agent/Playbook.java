package com.assessment.orchestrator.agent;

import com.assessment.orchestrator.agent.Artifacts.Criterion;
import com.assessment.orchestrator.agent.Artifacts.Design;
import com.assessment.orchestrator.agent.Artifacts.Edit;
import com.assessment.orchestrator.agent.Artifacts.Role;
import com.assessment.orchestrator.engine.Json;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Prepared engineering knowledge for one kind of requirement. Playbooks make runs repeatable without
 * a language model: the changes are written in advance, while everything around them (planning,
 * gates, integration, tests, policy checks) runs for real.
 *
 * @param keywords     words that link a requirement to this playbook; all of one group must occur
 * @param startingPoints components where the impact analysis begins
 */
public record Playbook(String id, String kind, String goal, List<List<String>> keywords, List<String> startingPoints,
                       List<Criterion> acceptanceCriteria, List<String> assumptions, List<String> outOfScope,
                       Design design, List<PlaybookTask> tasks) {

    /** @param drafts versions of the work; each rollback moves on to the next one */
    public record PlaybookTask(String id, Role role, String title, List<String> dependsOn, List<Draft> drafts) {
    }

    /** @param newFiles target path to the name of a file beside the playbook */
    public record Draft(String rationale, Map<String, String> newFiles, List<Edit> edits) {
        public Draft {
            newFiles = newFiles == null ? Map.of() : newFiles;
            edits = edits == null ? List.of() : edits;
        }
    }

    public static Playbook load(String id) {
        try {
            return Json.MAPPER.readValue(resource(id + "/playbook.json"), Playbook.class);
        } catch (IOException e) {
            throw new UncheckedIOException("Broken playbook " + id, e);
        }
    }

    public String file(String name) {
        return resource(id + "/" + name);
    }

    boolean matches(String requirement) {
        String text = requirement.toLowerCase();
        return keywords.stream().anyMatch(group -> group.stream().allMatch(text::contains));
    }

    static String resource(String name) {
        try (InputStream in = Playbook.class.getResourceAsStream("/playbooks/" + name)) {
            if (in == null) {
                throw new IllegalArgumentException("No playbook resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
