package com.assessment.orchestrator.governance;

import static org.assertj.core.api.Assertions.assertThat;

import com.assessment.orchestrator.governance.AuditLog.Event;
import com.assessment.orchestrator.governance.AuditLog.Type;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MetricsTest {

    @Test
    void measuresRecoveryAndSeparatesHumanWaitingTime() {
        Metrics metrics = Metrics.from(List.of(
                event(0, Type.RUN_STARTED, null),
                event(10, Type.STAGE_SUCCEEDED, "write"),
                event(20, Type.ATTEMPT_FAILED, "test"),
                event(20, Type.STAGE_FAILED, "test"),
                event(21, Type.ROLLED_BACK, "test"),
                event(50, Type.STAGE_SUCCEEDED, "test"),
                event(50, Type.WAITING_FOR_HUMAN, "approval"),
                event(80, Type.HUMAN_DECISION, "approval"),
                event(90, Type.STAGE_SUCCEEDED, "approval")));

        assertThat(metrics.stageSuccessRate()).isEqualTo(0.75);
        assertThat(metrics.rollbacks()).isEqualTo(1);
        assertThat(metrics.meanTimeToRecoverMs()).isEqualTo(30_000);
        assertThat(metrics.endToEndMs()).isEqualTo(90_000);
        assertThat(metrics.waitingForHumanMs()).isEqualTo(30_000);
    }

    @Test
    void aRunWithoutFailuresHasNoRecoveryTime() {
        assertThat(Metrics.from(List.of(event(0, Type.STAGE_SUCCEEDED, "a"))).meanTimeToRecoverMs()).isNull();
    }

    private static Event event(long second, Type type, String stage) {
        return new Event(1, Instant.ofEpochSecond(second), "test", type, stage, Map.of("retry", "false"), "", "");
    }
}
