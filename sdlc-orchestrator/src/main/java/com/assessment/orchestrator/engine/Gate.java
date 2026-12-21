package com.assessment.orchestrator.engine;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;
import java.util.function.Function;

/** A condition checked before (entry) or after (exit) a stage. Returns the problem, or empty to pass. */
@FunctionalInterface
public interface Gate {

    Gate OPEN = (context, output) -> Optional.empty();

    /** @param output the stage's result; null for entry gates */
    Optional<String> check(StageContext context, JsonNode output);

    static <T> Gate on(Class<T> type, Function<T, Optional<String>> check) {
        return (context, output) -> check.apply(Json.as(output, type));
    }
}
