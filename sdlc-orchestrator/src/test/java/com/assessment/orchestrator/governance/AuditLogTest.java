package com.assessment.orchestrator.governance;

import static org.assertj.core.api.Assertions.assertThat;

import com.assessment.orchestrator.governance.AuditLog.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AuditLogTest {

    @TempDir
    Path directory;
    private Path file;
    private String head;

    @BeforeEach
    void writeThreeEvents() {
        file = directory.resolve("audit.jsonl");
        AuditLog log = open();
        log.append("cli", Type.RUN_STARTED, null, Map.of());
        log.append("Ann", Type.HUMAN_DECISION, "design-approval", Map.of("decision", "approved"));
        log.append("engine", Type.RUN_FINISHED, null, Map.of());
        head = log.head();
    }

    @Test
    void anUntouchedLogIsIntactAfterReopening() {
        assertThat(open().events()).hasSize(3);
        assertThat(open().verify(head)).isEmpty();
    }

    @Test
    void noticesAChangedEvent() throws Exception {
        Files.writeString(file, Files.readString(file).replace("Ann", "Bob"));

        assertThat(open().verify(head)).hasValueSatisfying(problem -> assertThat(problem).contains("event 2"));
    }

    @Test
    void noticesARemovedEvent() throws Exception {
        List<String> lines = Files.readAllLines(file);
        Files.write(file, List.of(lines.get(0), lines.get(2)));

        assertThat(open().verify(head)).isPresent();
    }

    @Test
    void noticesEventsCutOffTheEnd() throws Exception {
        Files.write(file, Files.readAllLines(file).subList(0, 2));

        assertThat(open().verify(head)).hasValueSatisfying(problem -> assertThat(problem).contains("missing"));
    }

    private AuditLog open() {
        return new AuditLog(file, Clock.systemUTC(), event -> { });
    }
}
