package com.assessment.orchestrator.agent;

import java.util.List;
import java.util.Map;

/** The typed results that stages hand to each other. */
public final class Artifacts {

    private Artifacts() {
    }

    // ---- requirement understanding ----

    public record Option(String id, String meaning, String playbook) {
    }

    /** @param recommended option id used when nobody answers in unattended mode */
    public record Question(String id, String text, String because, List<Option> options, String recommended) {
    }

    public record Requirement(String original, String kind, String problem, List<String> matchedPlaybooks,
                              List<Question> questions) {
    }

    /** Question id to chosen option id. */
    public record Clarification(Map<String, String> choices, Map<String, String> answeredBy) {
    }

    // ---- codebase reasoning ----

    public record Component(String name, String path, String role, List<String> uses) {
    }

    public record Impact(String component, String path, String reason) {
    }

    public record CodebaseReport(int sourceFiles, List<Component> components, List<String> endpoints,
                                 List<Impact> impacts) {
    }

    // ---- plan and design ----

    public enum Role { IMPLEMENT, TEST, DOCUMENT }

    public record Task(String id, Role role, String title, List<String> dependsOn) {
    }

    /** @param test name of the test that proves the criterion, or null when a person has to judge it */
    public record Criterion(String text, String test) {
    }

    public record WorkPlan(String playbook, String goal, List<Task> tasks, List<Criterion> acceptanceCriteria,
                           List<String> assumptions, List<String> outOfScope) {
    }

    public record DesignDecision(String decision, String because, String rejected) {
    }

    public record Risk(String risk, String mitigation) {
    }

    public record Design(String summary, List<String> apiChanges, List<String> affectedFiles,
                         List<DesignDecision> decisions, List<Risk> risks) {
    }

    // ---- implementation ----

    public record NewFile(String path, String content) {
    }

    /** Replaces one exact occurrence of {@code find}. */
    public record Edit(String path, String find, String replace) {
    }

    public record ChangeSet(String rationale, List<NewFile> newFiles, List<Edit> edits) {
        public ChangeSet {
            newFiles = newFiles == null ? List.of() : newFiles;
            edits = edits == null ? List.of() : edits;
        }
    }

    public record Integration(List<String> changedFiles, int linesChanged, String patchHash) {
    }

    // ---- validation and release ----

    public record TestReport(int tests, int failures, int skipped, List<String> passed, long durationMs) {
    }

    public record Violation(String rule, String path, String detail) {
    }

    public record PolicyReport(List<String> rulesChecked, List<Violation> violations, String riskLevel) {
    }

    public record Check(String name, boolean passed, String evidence) {
    }

    public record Readiness(List<Check> checks) {
    }

    public record Release(String patchFile, String patchHash, String applyWith, String undoWith) {
    }
}
