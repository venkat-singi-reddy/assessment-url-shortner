package com.assessment.orchestrator.engine;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A node of the dependency graph.
 *
 * @param agents     the primary agent followed by its fallbacks; empty for a human stage
 * @param human      for a human stage: finds the person's decision, or empty while there is none
 * @param rollbackTo stages to redo when this one fails; empty means the run stops safely instead
 * @param external   extra input that does not come from another stage, such as the source tree
 */
public record Stage(
        String id,
        Set<String> dependsOn,
        List<Agent> agents,
        Function<RunState, Optional<JsonNode>> human,
        Gate entry,
        Gate exit,
        int maxAttempts,
        Duration timeout,
        Set<String> rollbackTo,
        Supplier<String> external) {

    public static Stage agent(String id, Set<String> dependsOn, Agent... agents) {
        return new Stage(id, dependsOn, List.of(agents), null, Gate.OPEN, Gate.OPEN, 3,
                Duration.ofMinutes(5), Set.of(), () -> "");
    }

    public static Stage human(String id, Set<String> dependsOn, Function<RunState, Optional<JsonNode>> decision) {
        return new Stage(id, dependsOn, List.of(), decision, Gate.OPEN, Gate.OPEN, 1,
                Duration.ZERO, Set.of(), () -> "");
    }

    public boolean isHuman() {
        return human != null;
    }

    public Stage entry(Gate gate) {
        return new Stage(id, dependsOn, agents, human, gate, exit, maxAttempts, timeout, rollbackTo, external);
    }

    public Stage exit(Gate gate) {
        return new Stage(id, dependsOn, agents, human, entry, gate, maxAttempts, timeout, rollbackTo, external);
    }

    public Stage timeout(Duration limit) {
        return new Stage(id, dependsOn, agents, human, entry, exit, maxAttempts, limit, rollbackTo, external);
    }

    public Stage rollbackTo(Set<String> stages) {
        return new Stage(id, dependsOn, agents, human, entry, exit, maxAttempts, timeout, stages, external);
    }

    public Stage external(Supplier<String> input) {
        return new Stage(id, dependsOn, agents, human, entry, exit, maxAttempts, timeout, rollbackTo, input);
    }
}
