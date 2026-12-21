package com.assessment.orchestrator.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The parts of a run that come before Maven starts, driven the way a person would. */
class MainTest {

    @TempDir
    Path runs;
    private String output;

    @Test
    void walksThroughTheHumanCheckpointsOfAnAmbiguousRequirement() throws Exception {
        assertThat(command("run", "--scenario", "ambiguous", "--source", "../url-shortener")).isEqualTo(3);
        assertThat(output).contains("What should make the links safer?");
        String run = onlyRun();

        assertThat(command("answer", run, "safer=nonsense", "--by", "Ann")).isEqualTo(2);
        assertThat(command("answer", run, "safer=limit-lifetime", "--by", "Ann")).isEqualTo(3);
        assertThat(output).contains("approve " + run + " design-approval");
        assertThat(Files.readString(runs.resolve(run).resolve("report.md")))
                .contains("`limit-lifetime` by Ann").contains("DefaultLifetime component");

        assertThat(command("approve", run, "release-approval", "--by", "Ann"))
                .as("nothing to approve yet").isEqualTo(2);
        assertThat(command("reject", run, "design-approval", "--by", "Ann", "--reason", "too strict")).isEqualTo(1);
        assertThat(output).contains("REJECTED").contains("too strict");
        assertThat(command("verify-audit", run)).isZero();
    }

    @Test
    void refusesToContinueWithATamperedAuditLog() throws Exception {
        command("run", "--scenario", "greenfield", "--source", "../url-shortener");
        String run = onlyRun();
        Path log = runs.resolve(run).resolve("audit.jsonl");
        Files.writeString(log, Files.readString(log).replace("requirement-analyst", "somebody-else"));

        assertThat(command("verify-audit", run)).isEqualTo(1);
        assertThat(command("approve", run, "design-approval", "--by", "Ann")).isEqualTo(1);
        assertThat(output).contains("altered");
    }

    @Test
    void explainsWrongUsage() {
        assertThat(command()).isEqualTo(2);
        assertThat(command("run")).isEqualTo(2);
        assertThat(command("run", "--scenario", "greenfield", "--source", "..", "--unattended")).isEqualTo(2);
        assertThat(command("status", "../secrets")).isEqualTo(2);
        assertThat(output).contains("Usage:");
    }

    private int command(String... arguments) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        String[] all = Stream.concat(Stream.of(arguments), Stream.of("--runs", runs.toString())).toArray(String[]::new);
        int exitCode = Main.execute(all, new PrintStream(bytes));
        output = bytes.toString();
        return exitCode;
    }

    private String onlyRun() throws Exception {
        try (Stream<Path> directories = Files.list(runs)) {
            return directories.map(path -> path.getFileName().toString()).findFirst().orElseThrow();
        }
    }
}
