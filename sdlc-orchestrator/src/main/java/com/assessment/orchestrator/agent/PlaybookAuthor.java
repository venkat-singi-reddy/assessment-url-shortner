package com.assessment.orchestrator.agent;

import com.assessment.orchestrator.agent.Artifacts.ChangeSet;
import com.assessment.orchestrator.agent.Artifacts.NewFile;
import com.assessment.orchestrator.agent.Artifacts.Task;
import com.assessment.orchestrator.agent.Artifacts.WorkPlan;
import com.assessment.orchestrator.agent.Playbook.Draft;
import com.assessment.orchestrator.agent.Playbook.PlaybookTask;
import com.assessment.orchestrator.engine.Agent;
import com.assessment.orchestrator.engine.StageContext;
import java.util.List;

/** Delivers the prepared change for a task. After feedback it moves on to the next draft. */
public final class PlaybookAuthor implements Agent {

    private final Task task;

    public PlaybookAuthor(Task task) {
        this.task = task;
    }

    @Override
    public String name() {
        return "playbook-author";
    }

    @Override
    public ChangeSet execute(StageContext context) {
        String playbookId = context.output(StageIds.WORK_PLAN, WorkPlan.class).playbook();
        if (playbookId == null) {
            throw new IllegalStateException(
                    "No playbook covers this requirement. Rephrase it, or let Claude write it with --author claude");
        }
        Playbook playbook = Playbook.load(playbookId);
        PlaybookTask prepared = playbook.tasks().stream()
                .filter(candidate -> candidate.id().equals(task.id())).findFirst().orElseThrow();
        Draft draft = prepared.drafts().get(Math.min(context.feedback().size(), prepared.drafts().size() - 1));
        List<NewFile> files = draft.newFiles().entrySet().stream()
                .map(file -> new NewFile(file.getKey(), playbook.file(file.getValue())))
                .sorted((a, b) -> a.path().compareTo(b.path())).toList();
        return new ChangeSet(draft.rationale(), files, draft.edits());
    }
}
