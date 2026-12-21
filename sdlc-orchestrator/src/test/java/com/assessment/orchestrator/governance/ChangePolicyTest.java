package com.assessment.orchestrator.governance;

import static org.assertj.core.api.Assertions.assertThat;

import com.assessment.orchestrator.agent.Artifacts.ChangeSet;
import com.assessment.orchestrator.agent.Artifacts.Edit;
import com.assessment.orchestrator.agent.Artifacts.NewFile;
import com.assessment.orchestrator.agent.Artifacts.PolicyReport;
import com.assessment.orchestrator.agent.Artifacts.Role;
import com.assessment.orchestrator.agent.Artifacts.Violation;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ChangePolicyTest {

    private static final String MAIN = "src/main/java/A.java";
    private static final ChangeSet A_TEST = newFile("src/test/java/ATest.java", "class ATest {}");

    @ParameterizedTest
    @CsvSource({
            "IMPLEMENT, src/test/java/ATest.java",
            "IMPLEMENT, pom.xml",
            "IMPLEMENT, src/main/java/../../../pom.xml",
            "IMPLEMENT, /etc/passwd",
            "TEST, src/main/java/A.java",
            "DOCUMENT, README.md"})
    void eachRoleWritesOnlyItsOwnPaths(Role role, String path) {
        assertThat(ChangePolicy.outsideScope(role, newFile(path, ""))).isPresent();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            no-secrets               | String password = "hunter22";
            no-secrets               | String id = "AKIAABCDEFGHIJKLMNOP";
            no-process-or-reflection | new ProcessBuilder("sh").start();
            no-sql-concatenation     | "select * from t where id = " + id
            no-disabled-tests        | @Disabled void test() {}
            """)
    void reportsForbiddenContent(String rule, String code) {
        assertThat(review(newFile(MAIN, code), 1).violations()).extracting(Violation::rule).containsExactly(rule);
    }

    @Test
    void appliedMigrationsMayNotBeEdited() {
        ChangeSet edit = new ChangeSet("", List.of(),
                List.of(new Edit("src/main/resources/db/migration/V1__create_links.sql", "a", "b")));

        assertThat(review(edit, 1).violations()).extracting(Violation::rule).containsExactly("protected-files");
    }

    @Test
    void codeNeedsTestsAndAReviewableSize() {
        PolicyReport report = ChangePolicy.review(
                Map.of(Role.IMPLEMENT, List.of(newFile(MAIN, "class A {}"))), ChangePolicy.MAX_CHANGED_LINES + 1);

        assertThat(report.violations()).extracting(Violation::rule).containsExactly("change-size", "tests-included");
    }

    @Test
    void ratesTheRiskByWhatIsTouched() {
        assertThat(review(newFile(MAIN, "class A {}"), 1).riskLevel()).isEqualTo("LOW");
        assertThat(review(new ChangeSet("", List.of(), List.of(new Edit(MAIN, "a", "b"))), 1).riskLevel())
                .isEqualTo("MEDIUM");
        assertThat(review(newFile("src/main/resources/db/migration/V2__x.sql", ""), 1).riskLevel()).isEqualTo("HIGH");
    }

    private static PolicyReport review(ChangeSet implementation, int lines) {
        return ChangePolicy.review(
                Map.of(Role.IMPLEMENT, List.of(implementation), Role.TEST, List.of(A_TEST)), lines);
    }

    private static ChangeSet newFile(String path, String content) {
        return new ChangeSet("", List.of(new NewFile(path, content)), List.of());
    }
}
