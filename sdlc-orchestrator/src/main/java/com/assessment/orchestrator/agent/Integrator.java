package com.assessment.orchestrator.agent;

import com.assessment.orchestrator.agent.Artifacts.ChangeSet;
import com.assessment.orchestrator.agent.Artifacts.Edit;
import com.assessment.orchestrator.agent.Artifacts.Integration;
import com.assessment.orchestrator.agent.Artifacts.NewFile;
import com.assessment.orchestrator.agent.Artifacts.Task;
import com.assessment.orchestrator.agent.Artifacts.WorkPlan;
import com.assessment.orchestrator.engine.Agent;
import com.assessment.orchestrator.engine.Json;
import com.assessment.orchestrator.engine.StageContext;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Where the parallel tasks meet. It always starts from a fresh copy of the source, so a rollback
 * needs no undo step: nothing of the earlier version is left.
 */
public final class Integrator implements Agent {

    private final SourceTree source;
    private final Path workspace;

    public Integrator(SourceTree source, Path workspace) {
        this.source = source;
        this.workspace = workspace;
    }

    @Override
    public String name() {
        return "integrator";
    }

    @Override
    public Integration execute(StageContext context) throws IOException, InterruptedException {
        source.copyTo(workspace);
        git("init", "-q");
        Files.writeString(workspace.resolve(".git/info/exclude"), "target/\ndata/\n");
        git("add", "-A");
        git("-c", "user.name=orchestrator", "-c", "user.email=orchestrator@localhost",
                "-c", "commit.gpgsign=false", "commit", "-q", "--no-verify", "-m", "baseline");

        for (Task task : context.output(StageIds.WORK_PLAN, WorkPlan.class).tasks()) {
            apply(context.output(StageIds.task(task.id()), ChangeSet.class));
        }
        git("add", "-A");
        List<String> files = git("diff", "--cached", "--name-only").lines().toList();
        int lines = git("diff", "--cached", "--numstat").lines().map(line -> line.split("\t"))
                .filter(columns -> !columns[0].equals("-"))
                .mapToInt(columns -> Integer.parseInt(columns[0]) + Integer.parseInt(columns[1])).sum();
        return new Integration(files, lines, Json.sha256(patch()));
    }

    String patch() throws IOException, InterruptedException {
        return git("diff", "--cached");
    }

    private void apply(ChangeSet change) throws IOException {
        for (NewFile file : change.newFiles()) {
            Path target = inWorkspace(file.path());
            if (Files.exists(target)) {
                throw new IllegalStateException(file.path() + " already exists; change it with an edit");
            }
            Files.createDirectories(target.getParent());
            Files.writeString(target, file.content());
        }
        for (Edit edit : change.edits()) {
            Path target = inWorkspace(edit.path());
            String text = Files.readString(target).replace("\r\n", "\n");
            int first = text.indexOf(edit.find());
            if (first < 0 || edit.find().isEmpty() || text.indexOf(edit.find(), first + 1) >= 0) {
                throw new IllegalStateException("Edit of " + edit.path() + " must match exactly once: " + edit.find());
            }
            Files.writeString(target, text.replace(edit.find(), edit.replace()));
        }
    }

    private Path inWorkspace(String path) {
        Path target = workspace.resolve(path).normalize();
        if (!target.startsWith(workspace)) {
            throw new IllegalStateException(path + " is outside the workspace");
        }
        return target;
    }

    private String git(String... arguments) throws IOException, InterruptedException {
        String[] command = new String[arguments.length + 3];
        command[0] = "git";
        command[1] = "-c";
        command[2] = "core.autocrlf=false";
        System.arraycopy(arguments, 0, command, 3, arguments.length);
        return Shell.mustRun(workspace, command);
    }
}
