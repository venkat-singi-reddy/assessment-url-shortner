package com.assessment.orchestrator.agent;

import com.assessment.orchestrator.agent.Artifacts.ChangeSet;
import com.assessment.orchestrator.agent.Artifacts.Check;
import com.assessment.orchestrator.agent.Artifacts.Criterion;
import com.assessment.orchestrator.agent.Artifacts.Integration;
import com.assessment.orchestrator.agent.Artifacts.PolicyReport;
import com.assessment.orchestrator.agent.Artifacts.Readiness;
import com.assessment.orchestrator.agent.Artifacts.Release;
import com.assessment.orchestrator.agent.Artifacts.Role;
import com.assessment.orchestrator.agent.Artifacts.Task;
import com.assessment.orchestrator.agent.Artifacts.TestReport;
import com.assessment.orchestrator.agent.Artifacts.WorkPlan;
import com.assessment.orchestrator.engine.Json;
import com.assessment.orchestrator.engine.StageContext;
import com.assessment.orchestrator.governance.ChangePolicy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Collects the evidence for a release and, once approved, writes the patch. */
public final class ReleaseManager {

    private ReleaseManager() {
    }

    public static PolicyReport reviewPolicy(StageContext context) {
        Map<Role, List<ChangeSet>> changes = new EnumMap<>(Role.class);
        for (Task task : context.output(StageIds.WORK_PLAN, WorkPlan.class).tasks()) {
            changes.computeIfAbsent(task.role(), role -> new ArrayList<>())
                    .add(context.output(StageIds.task(task.id()), ChangeSet.class));
        }
        return ChangePolicy.review(changes, context.output(StageIds.INTEGRATION, Integration.class).linesChanged());
    }

    public static Readiness checkReadiness(StageContext context) {
        TestReport tests = context.output(StageIds.TESTS, TestReport.class);
        PolicyReport policy = context.output(StageIds.POLICY, PolicyReport.class);
        List<Check> checks = new ArrayList<>();
        checks.add(new Check("All tests pass", tests.tests() > 0 && tests.failures() == 0,
                tests.tests() + " tests, " + tests.failures() + " failed, " + tests.skipped() + " skipped"));
        checks.add(new Check("No policy violations", policy.violations().isEmpty(),
                policy.rulesChecked().size() + " rules checked, risk " + policy.riskLevel()));
        for (Criterion criterion : context.output(StageIds.WORK_PLAN, WorkPlan.class).acceptanceCriteria()) {
            boolean proven = tests.passed().stream()
                    .anyMatch(test -> test.equals(criterion.test()) || test.startsWith(criterion.test() + "("));
            checks.add(new Check(criterion.text(), proven, criterion.test()));
        }
        return new Readiness(checks);
    }

    /** Writes the patch for a person to apply. The orchestrator itself never touches the repository. */
    public static Release release(StageContext context, Integrator integrator, SourceTree source,
                                  Path runDirectory) throws IOException, InterruptedException {
        String patch = integrator.patch();
        String hash = Json.sha256(patch);
        if (!hash.equals(context.output(StageIds.INTEGRATION, Integration.class).patchHash())) {
            throw new IllegalStateException("The workspace changed after it was tested and approved");
        }
        Files.writeString(runDirectory.resolve("change.patch"), patch);
        Path repository = repositoryOf(source.root());
        String patchFile = quoted(runDirectory.startsWith(repository)
                ? repository.relativize(runDirectory.resolve("change.patch")) : runDirectory.resolve("change.patch"));
        String directory = source.root().equals(repository)
                ? "" : "--directory=" + quoted(repository.relativize(source.root())) + " ";
        return new Release(patchFile, hash, "git apply " + directory + patchFile,
                "git apply --reverse " + directory + patchFile);
    }

    /** The commands are meant to be run from here. Without a repository, that is the project itself. */
    private static Path repositoryOf(Path project) {
        for (Path directory = project; directory != null; directory = directory.getParent()) {
            if (Files.exists(directory.resolve(".git"))) {
                return directory;
            }
        }
        return project;
    }

    private static String quoted(Path path) {
        String text = path.toString().replace('\\', '/');
        return text.contains(" ") ? '"' + text + '"' : text;
    }
}
