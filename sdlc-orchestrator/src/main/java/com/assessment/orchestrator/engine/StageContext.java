package com.assessment.orchestrator.engine;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

/**
 * Read-only snapshot handed to an agent: everything decided upstream, plus what went wrong in
 * earlier rounds.
 */
public record StageContext(String stageId, String requirement, Map<String, JsonNode> outputs, List<Feedback> feedback) {

    /** Why an earlier version of the work was sent back. */
    public record Feedback(String fromStage, String message) {
    }

    public boolean has(String stage) {
        return outputs.containsKey(stage);
    }

    public <T> T output(String stage, Class<T> type) {
        JsonNode node = outputs.get(stage);
        if (node == null) {
            throw new IllegalStateException("Stage " + stageId + " needs the output of " + stage);
        }
        return Json.as(node, type);
    }
}
