package com.assessment.orchestrator.cli;

import com.assessment.orchestrator.agent.Artifacts.Question;
import com.assessment.orchestrator.agent.Artifacts.Requirement;
import com.assessment.orchestrator.agent.SdlcPlanner;
import com.assessment.orchestrator.agent.SourceTree;
import com.assessment.orchestrator.agent.StageIds;
import com.assessment.orchestrator.engine.Engine;
import com.assessment.orchestrator.engine.Json;
import com.assessment.orchestrator.engine.RunState;
import com.assessment.orchestrator.engine.RunState.Answer;
import com.assessment.orchestrator.engine.RunState.Decision;
import com.assessment.orchestrator.engine.RunState.Options;
import com.assessment.orchestrator.engine.RunState.RunStatus;
import com.assessment.orchestrator.engine.RunState.StageStatus;
import com.assessment.orchestrator.governance.AuditLog;
import com.assessment.orchestrator.governance.AuditLog.Event;
import com.assessment.orchestrator.governance.AuditLog.Type;
import com.assessment.orchestrator.governance.Metrics;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/** Command line. Exit codes: 0 finished, 3 waiting for a person, 1 stopped or rejected, 2 wrong usage. */
public final class Main {

    private static final Map<String, String> SCENARIOS = Map.of(
            "greenfield", "Let API clients shorten many URLs with one call",
            "brownfield", "Our click numbers are wrong: do not count bot traffic as clicks",
            "ambiguous", "Make the short links safer");

    private static final String USAGE = """
            Usage: java -jar sdlc-orchestrator.jar <command>

              run --scenario greenfield|brownfield|ambiguous   start a prepared scenario
              run --requirement "text"                         start with your own requirement
                  --by NAME --unattended   approve every checkpoint automatically (demo only)
                  --answer question=option answer a question in advance; needs --by
                  --author claude          let Claude write the changes; sends source code to the API
                  --fault stage=N          make the first N attempts of a stage fail
                  --source DIR             project to work on (default url-shortener)

              status  RUN                               show stages and open checkpoints
              approve RUN CHECKPOINT --by NAME          approve and continue
              reject  RUN CHECKPOINT --by NAME --reason "text"
              answer  RUN question=option --by NAME     answer or change an answer, then continue
              stop    RUN                               ask a running run to stop safely
              resume  RUN                               continue after a stop or crash
              verify-audit RUN                          check the audit log for tampering
              metrics                                   reliability over all runs

              --runs DIR is accepted everywhere (default runs)""";

    private static final class UsageException extends RuntimeException {
        UsageException(String message) {
            super(message);
        }
    }

    private final PrintStream out;
    private final Arguments arguments;
    private final Path runs;

    private Main(Arguments arguments, PrintStream out) {
        this.arguments = arguments;
        this.out = out;
        this.runs = Path.of(arguments.option("runs", "runs")).toAbsolutePath().normalize();
    }

    public static void main(String[] args) {
        System.exit(execute(args, System.out));
    }

    static int execute(String[] args, PrintStream out) {
        try {
            Arguments arguments = Arguments.parse(args);
            return new Main(arguments, out).dispatch();
        } catch (UsageException e) {
            out.println(e.getMessage() + "\n\n" + USAGE);
            return 2;
        } catch (IOException | UncheckedIOException | IllegalStateException e) {
            out.println("Error: " + e.getMessage());
            return 1;
        }
    }

    private int dispatch() throws IOException {
        return switch (arguments.positional(0, "command")) {
            case "run" -> start();
            case "status" -> status();
            case "approve" -> decide(true);
            case "reject" -> decide(false);
            case "answer" -> answer();
            case "stop" -> stop();
            case "resume" -> resume();
            case "verify-audit" -> verifyAudit();
            case "metrics" -> metrics();
            default -> throw new UsageException("Unknown command " + arguments.positional(0, "command"));
        };
    }

    // ---- commands ----

    private int start() throws IOException {
        String scenario = arguments.option("scenario", null);
        String requirement = scenario == null ? arguments.option("requirement", null) : SCENARIOS.get(scenario);
        if (requirement == null || requirement.isBlank()) {
            throw new UsageException("Give --scenario or --requirement");
        }
        Path source = Path.of(arguments.option("source", "url-shortener")).toAbsolutePath().normalize();
        if (!Files.exists(source.resolve("pom.xml"))) {
            throw new UsageException("No Maven project in " + source + ". Start from the repository root or use --source");
        }
        if (runs.startsWith(source)) {
            throw new UsageException("--runs must be outside the source project");
        }
        String author = arguments.option("author", "playbook");
        if (!List.of("playbook", "claude").contains(author)) {
            throw new UsageException("--author must be playbook or claude");
        }

        RunState state = new RunState();
        state.runId = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC).format(Instant.now())
                + "-" + (scenario == null ? "custom" : scenario);
        state.requirement = requirement;
        state.options = new Options(source.toString(), author,
                arguments.has("unattended") ? arguments.required("by") : null, faults());
        for (String answer : arguments.all("answer")) {
            String[] pair = pair(answer);
            state.answers.put(pair[0], new Answer(pair[1], arguments.required("by"), false));
        }
        Files.createDirectories(directory(state.runId));
        AuditLog audit = audit(state.runId);
        audit.append("cli", Type.RUN_STARTED, null, Map.of(
                "requirement", requirement, "author", author, "unattended", String.valueOf(arguments.has("unattended"))));
        out.println("Run " + state.runId + "\nRequirement: " + requirement);
        return execute(state, audit);
    }

    private int decide(boolean approved) throws IOException {
        RunState state = load();
        String checkpoint = arguments.positional(2, "checkpoint");
        RunState.StageState stage = state.stages.get(checkpoint);
        if (stage == null || stage.status != StageStatus.WAITING_FOR_HUMAN
                || checkpoint.equals(StageIds.CLARIFICATION)) {
            throw new UsageException(checkpoint + " is not waiting for an approval");
        }
        String by = arguments.required("by");
        String reason = approved ? arguments.option("reason", "") : arguments.required("reason");
        state.decisions.put(checkpoint, new Decision(approved, by, reason, stage.inputHash, false, Instant.now()));
        AuditLog audit = audit(state.runId);
        audit.append(by, Type.HUMAN_DECISION, checkpoint, Map.of(
                "decision", approved ? "approved" : "rejected", "reason", reason, "subject", stage.inputHash));
        return execute(state, audit);
    }

    private int answer() throws IOException {
        RunState state = load();
        String[] pair = pair(arguments.positional(2, "question=option"));
        Requirement requirement = state.lastOutput(StageIds.REQUIREMENT, Requirement.class);
        boolean valid = requirement != null && requirement.questions().stream()
                .filter(question -> question.id().equals(pair[0]))
                .flatMap(question -> question.options().stream()).anyMatch(option -> option.id().equals(pair[1]));
        if (!valid) {
            throw new UsageException(arguments.positional(2, "") + " does not answer an open question");
        }
        String by = arguments.required("by");
        state.answers.put(pair[0], new Answer(pair[1], by, false));
        AuditLog audit = audit(state.runId);
        audit.append(by, Type.HUMAN_DECISION, StageIds.CLARIFICATION, Map.of(pair[0], pair[1]));
        return execute(state, audit);
    }

    private int resume() throws IOException {
        RunState state = load();
        AuditLog audit = audit(state.runId);
        Files.deleteIfExists(directory(state.runId).resolve(Engine.STOP_FILE));
        audit.append("cli", Type.RUN_RESUMED, null, Map.of());
        return execute(state, audit);
    }

    private int stop() throws IOException {
        Files.writeString(directory(load().runId).resolve(Engine.STOP_FILE), "");
        out.println("Stop requested");
        return 0;
    }

    private int status() {
        RunState state = load();
        describe(state);
        return exitCode(state.status);
    }

    private int verifyAudit() {
        RunState state = load();
        AuditLog audit = audit(state.runId);
        var problem = audit.verify(state.auditHead);
        out.println(problem.orElse(audit.events().size() + " events, intact"));
        return problem.isPresent() ? 1 : 0;
    }

    private int metrics() throws IOException {
        List<Metrics> all = new ArrayList<>();
        int succeeded = 0;
        if (Files.isDirectory(runs)) {
            try (Stream<Path> directories = Files.list(runs)) {
                for (Path directory : directories.filter(d -> Files.exists(d.resolve(Engine.STATE_FILE))).sorted().toList()) {
                    all.add(Metrics.from(audit(directory.getFileName().toString()).events()));
                    if (RunState.load(directory.resolve(Engine.STATE_FILE)).status == RunStatus.SUCCEEDED) {
                        succeeded++;
                    }
                }
            }
        }
        out.printf("Runs: %d, succeeded: %d%n", all.size(), succeeded);
        out.printf("Retries: %d, fallbacks: %d, rollbacks: %d%n", all.stream().mapToInt(Metrics::retries).sum(),
                all.stream().mapToInt(Metrics::fallbacks).sum(), all.stream().mapToInt(Metrics::rollbacks).sum());
        all.stream().filter(m -> m.meanTimeToRecoverMs() != null).mapToLong(Metrics::meanTimeToRecoverMs).average()
                .ifPresent(ms -> out.printf("Mean time to recover: %.1f s%n", ms / 1000));
        all.stream().mapToLong(m -> m.endToEndMs() - m.waitingForHumanMs()).average()
                .ifPresent(ms -> out.printf("Mean working time per run: %.1f s%n", ms / 1000));
        return 0;
    }

    // ---- running ----

    private int execute(RunState state, AuditLog audit) throws IOException {
        Path directory = directory(state.runId);
        audit.verify(state.auditHead).ifPresent(problem -> {
            throw new IllegalStateException(problem + ". Refusing to continue run " + state.runId);
        });
        SdlcPlanner planner = new SdlcPlanner(new SourceTree(Path.of(state.options.source())), directory,
                state.options.faults());
        new Engine(planner, state, directory, audit, Engine.Limits.DEFAULT).run();

        Files.writeString(directory.resolve("report.md"), Report.of(state, planner.plan(state), audit));
        Files.writeString(directory.resolve("metrics.json"),
                Json.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(Metrics.from(audit.events())) + "\n");
        describe(state);
        return exitCode(state.status);
    }

    private void describe(RunState state) {
        out.println("\n" + state.status + (state.statusReason == null ? "" : ": " + state.statusReason));
        state.stages.forEach((id, stage) -> out.printf("  %-24s %s%n", id, stage.status));
        out.println("Report: " + directory(state.runId).resolve("report.md"));
        if (state.status != RunStatus.WAITING_FOR_HUMAN) {
            return;
        }
        state.stages.forEach((id, stage) -> {
            if (stage.status != StageStatus.WAITING_FOR_HUMAN) {
                return;
            }
            if (id.equals(StageIds.CLARIFICATION)) {
                for (Question question : state.lastOutput(StageIds.REQUIREMENT, Requirement.class).questions()) {
                    out.println("\n" + question.text() + " " + question.because());
                    question.options().forEach(option -> out.println("  " + option.id() + ": " + option.meaning()));
                    out.println("Next: answer " + state.runId + " " + question.id() + "="
                            + question.recommended() + " --by YOUR_NAME");
                }
            } else {
                out.println("\nRead the report, then: approve " + state.runId + " " + id + " --by YOUR_NAME");
            }
        });
    }

    private static int exitCode(RunStatus status) {
        return switch (status) {
            case SUCCEEDED -> 0;
            case WAITING_FOR_HUMAN, RUNNING -> 3;
            case STOPPED, REJECTED -> 1;
        };
    }

    private RunState load() {
        Path file = directory(arguments.positional(1, "run")).resolve(Engine.STATE_FILE);
        if (!Files.exists(file)) {
            throw new UsageException("No run " + arguments.positional(1, "run") + " in " + runs);
        }
        return RunState.load(file);
    }

    private Path directory(String runId) {
        if (!runId.matches("[A-Za-z0-9-]+")) {
            throw new UsageException("Invalid run id " + runId);
        }
        return runs.resolve(runId);
    }

    private AuditLog audit(String runId) {
        return new AuditLog(directory(runId).resolve("audit.jsonl"), Clock.systemUTC(), this::print);
    }

    private void print(Event event) {
        out.printf("%s  %-18s %-24s %s%n", event.at().atZone(ZoneOffset.UTC).toLocalTime().withNano(0), event.type(),
                event.stage() == null ? "" : event.stage(), switch (event.type()) {
                    case ATTEMPT_FAILED, STAGE_FAILED -> event.details().get("error");
                    case SAFE_STOP -> event.details().get("reason");
                    case ROLLED_BACK -> "redo " + event.details().get("redo");
                    case STAGE_STARTED -> event.actor();
                    default -> "";
                });
    }

    private Map<String, Integer> faults() {
        Map<String, Integer> faults = new TreeMap<>();
        for (String fault : arguments.all("fault")) {
            String[] pair = pair(fault);
            if (!pair[1].matches("\\d{1,3}")) {
                throw new UsageException("--fault needs a number, not " + pair[1]);
            }
            faults.put(pair[0], Integer.parseInt(pair[1]));
        }
        return faults;
    }

    private static String[] pair(String text) {
        String[] pair = text.split("=", 2);
        if (pair.length != 2 || pair[0].isBlank() || pair[1].isBlank()) {
            throw new UsageException("Expected name=value, not " + text);
        }
        return pair;
    }

    private record Arguments(List<String> positional, Map<String, List<String>> options) {

        private static final List<String> FLAGS = List.of("unattended");
        private static final List<String> VALUES = List.of("scenario", "requirement", "by", "answer", "author",
                "fault", "source", "runs", "reason");

        static Arguments parse(String[] args) {
            List<String> positional = new ArrayList<>();
            Map<String, List<String>> options = new TreeMap<>();
            for (int i = 0; i < args.length; i++) {
                if (!args[i].startsWith("--")) {
                    positional.add(args[i]);
                    continue;
                }
                String name = args[i].substring(2);
                if (FLAGS.contains(name)) {
                    options.put(name, List.of("true"));
                } else if (VALUES.contains(name) && i + 1 < args.length) {
                    options.computeIfAbsent(name, key -> new ArrayList<>()).add(args[++i]);
                } else {
                    throw new UsageException("Unknown option or missing value: " + args[i]);
                }
            }
            return new Arguments(positional, options);
        }

        String positional(int index, String name) {
            if (index >= positional.size()) {
                throw new UsageException("Missing " + name);
            }
            return positional.get(index);
        }

        String option(String name, String fallback) {
            return has(name) ? options.get(name).getLast() : fallback;
        }

        String required(String name) {
            String value = option(name, "");
            if (value.isBlank()) {
                throw new UsageException("Missing --" + name);
            }
            return value;
        }

        List<String> all(String name) {
            return options.getOrDefault(name, List.of());
        }

        boolean has(String name) {
            return options.containsKey(name);
        }
    }
}
