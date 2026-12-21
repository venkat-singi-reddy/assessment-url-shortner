package com.assessment.orchestrator.agent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * Runs a command with only the listed environment variables. Generated code runs during the tests,
 * so API keys and tokens of the person running the tool must not be visible to it.
 */
final class Shell {

    private static final Set<String> PASSED_ON = Set.of("PATH", "HOME", "USERPROFILE", "JAVA_HOME", "M2_HOME",
            "MAVEN_OPTS", "JAVA_TOOL_OPTIONS", "TMP", "TEMP", "TMPDIR", "SYSTEMROOT", "COMSPEC", "PATHEXT",
            "APPDATA", "LOCALAPPDATA", "LANG");

    record Result(int exitCode, String output) {
    }

    private Shell() {
    }

    static Result run(Path directory, List<String> command) throws IOException, InterruptedException {
        // A file rather than a pipe, so waiting for the process can be interrupted by a timeout.
        Path log = Files.createTempFile("orchestrator", ".log");
        ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile())
                .redirectErrorStream(true).redirectOutput(log.toFile());
        builder.environment().keySet().removeIf(name -> !PASSED_ON.contains(name.toUpperCase()));
        Process process = builder.start();
        try {
            int exitCode = process.waitFor();
            return new Result(exitCode, Files.readString(log));
        } finally {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            Files.deleteIfExists(log);
        }
    }

    static String mustRun(Path directory, String... command) throws IOException, InterruptedException {
        Result result = run(directory, List.of(command));
        if (result.exitCode() != 0) {
            throw new IllegalStateException(String.join(" ", command) + " failed: " + result.output());
        }
        return result.output();
    }
}
