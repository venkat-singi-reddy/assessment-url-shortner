package com.assessment.orchestrator.governance;

import com.assessment.orchestrator.agent.Artifacts.ChangeSet;
import com.assessment.orchestrator.agent.Artifacts.Edit;
import com.assessment.orchestrator.agent.Artifacts.NewFile;
import com.assessment.orchestrator.agent.Artifacts.PolicyReport;
import com.assessment.orchestrator.agent.Artifacts.Role;
import com.assessment.orchestrator.agent.Artifacts.Violation;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Guardrails for security, compliance and change control. They judge proposed changes, not intentions. */
public final class ChangePolicy {

    static final int MAX_CHANGED_LINES = 600;

    private record ContentRule(String name, Pattern forbidden, String detail) {
    }

    private static final List<ContentRule> CONTENT_RULES = List.of(
            new ContentRule("no-secrets", Pattern.compile(
                    "AKIA[0-9A-Z]{16}|-----BEGIN [A-Z ]*PRIVATE KEY|sk-ant-[A-Za-z0-9]"
                            + "|(?i)(password|secret|api[_-]?key)\\s*[=:]\\s*\"[^\"$]{4,}\""),
                    "looks like a credential"),
            new ContentRule("no-process-or-reflection", Pattern.compile(
                    "Runtime\\.getRuntime|ProcessBuilder|ObjectInputStream|\\.setAccessible\\("),
                    "starts processes, deserializes objects or bypasses access checks"),
            new ContentRule("no-sql-concatenation", Pattern.compile(
                    "(?i)\"\\s*(select|insert|update|delete)\\b[^\"]*\"\\s*\\+"),
                    "builds SQL from strings; use bind parameters"),
            new ContentRule("no-disabled-tests", Pattern.compile("@Disabled|@Ignore|-DskipTests"),
                    "switches tests off"));

    private static final List<String> RULES = List.of("path-scope", "protected-files", "no-secrets",
            "no-process-or-reflection", "no-sql-concatenation", "no-disabled-tests", "change-size", "tests-included");

    private ChangePolicy() {
    }

    public static List<String> allowedPaths(Role role) {
        return switch (role) {
            case IMPLEMENT -> List.of("src/main/java/", "src/main/resources/");
            case TEST -> List.of("src/test/");
            case DOCUMENT -> List.of("docs/");
        };
    }

    /** Checked as soon as an author delivers, before anything touches a disk. */
    public static Optional<String> outsideScope(Role role, ChangeSet change) {
        return paths(change).filter(path -> !isInside(path, allowedPaths(role))).findFirst()
                .map(path -> role + " may not write " + path);
    }

    public static PolicyReport review(Map<Role, List<ChangeSet>> changes, int linesChanged) {
        List<Violation> violations = new ArrayList<>();
        boolean changesSchema = false;
        boolean changesExistingCode = false;
        for (var entry : changes.entrySet()) {
            for (ChangeSet change : entry.getValue()) {
                outsideScope(entry.getKey(), change)
                        .ifPresent(detail -> violations.add(new Violation("path-scope", null, detail)));
                for (NewFile file : change.newFiles()) {
                    changesSchema |= file.path().contains("/db/migration/");
                    scan(file.path(), file.content(), violations);
                }
                for (Edit edit : change.edits()) {
                    changesExistingCode |= entry.getKey() == Role.IMPLEMENT;
                    if (edit.path().contains("/db/migration/")) {
                        violations.add(new Violation("protected-files", edit.path(),
                                "applied migrations are immutable; add a new one"));
                    }
                    scan(edit.path(), edit.replace(), violations);
                }
            }
        }
        if (linesChanged > MAX_CHANGED_LINES) {
            violations.add(new Violation("change-size", null,
                    linesChanged + " changed lines; more than " + MAX_CHANGED_LINES + " cannot be reviewed well"));
        }
        if (changes.containsKey(Role.IMPLEMENT) && !changes.containsKey(Role.TEST)) {
            violations.add(new Violation("tests-included", null, "code changes need tests"));
        }
        String risk = changesSchema ? "HIGH" : changesExistingCode ? "MEDIUM" : "LOW";
        return new PolicyReport(RULES, violations, risk);
    }

    private static void scan(String path, String text, List<Violation> violations) {
        for (ContentRule rule : CONTENT_RULES) {
            if (rule.forbidden().matcher(text).find()) {
                violations.add(new Violation(rule.name(), path, rule.detail()));
            }
        }
    }

    private static Stream<String> paths(ChangeSet change) {
        return Stream.concat(change.newFiles().stream().map(NewFile::path),
                change.edits().stream().map(Edit::path));
    }

    private static boolean isInside(String path, List<String> allowed) {
        return !path.contains("..") && !path.contains("\\") && allowed.stream().anyMatch(path::startsWith);
    }
}
