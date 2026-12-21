package com.assessment.orchestrator.engine;

import com.assessment.orchestrator.engine.StageContext.Feedback;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Everything needed to continue a run in another process. Only the engine thread changes it. */
public class RunState {

    public enum RunStatus { RUNNING, WAITING_FOR_HUMAN, SUCCEEDED, STOPPED, REJECTED }

    public enum StageStatus { PENDING, RUNNING, WAITING_FOR_HUMAN, SUCCEEDED, FAILED }

    public static class StageState {
        public StageStatus status = StageStatus.PENDING;
        /** Hash of the inputs the current output was made from. */
        public String inputHash;
        /** Inputs that already failed; running them again unchanged would not help. */
        public String failedInputHash;
        public JsonNode output;
        public String producedBy;
        public String error;
    }

    /** @param subjectHash hash of what the person reviewed; the decision is void for anything else */
    public record Decision(boolean approved, String by, String reason, String subjectHash, boolean automatic,
                           Instant at) {
    }

    public record Answer(String choice, String by, boolean automatic) {
    }

    /** Settings fixed when the run starts. */
    public record Options(String source, String author, String autoApprover, Map<String, Integer> faults) {
    }

    public String runId;
    public String requirement;
    public Options options;
    public RunStatus status = RunStatus.RUNNING;
    public String statusReason;
    public int rollbacks;
    public Map<String, StageState> stages = new LinkedHashMap<>();
    public Map<String, Decision> decisions = new LinkedHashMap<>();
    public Map<String, Answer> answers = new LinkedHashMap<>();
    public List<Feedback> feedback = new ArrayList<>();
    /** Last audit hash known to this state, so a shortened audit log is noticed. */
    public String auditHead;

    public StageState stage(String id) {
        return stages.computeIfAbsent(id, key -> new StageState());
    }

    /** The latest output of a stage, even while the stage is being redone. */
    public <T> T lastOutput(String id, Class<T> type) {
        StageState stage = stages.get(id);
        return stage == null || stage.output == null ? null : Json.as(stage.output, type);
    }

    /** Written to a temporary file first, so a crash cannot leave half a file behind. */
    public void save(Path file) {
        try {
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, Json.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(this));
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static RunState load(Path file) {
        try {
            return Json.MAPPER.readValue(file.toFile(), RunState.class);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read run state " + file, e);
        }
    }
}
