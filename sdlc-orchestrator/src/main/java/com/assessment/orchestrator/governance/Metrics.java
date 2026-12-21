package com.assessment.orchestrator.governance;

import com.assessment.orchestrator.governance.AuditLog.Event;
import com.assessment.orchestrator.governance.AuditLog.Type;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reliability figures, calculated from the audit log alone so they cannot disagree with it.
 *
 * @param stageSuccessRate    share of stage executions that succeeded
 * @param meanTimeToRecoverMs mean time from a stage's first failure to its next success; null when
 *                            nothing recovered
 * @param endToEndMs          first event to last event
 * @param waitingForHumanMs   the part of {@code endToEndMs} spent waiting for a person
 */
public record Metrics(int stagesSucceeded, int stagesFailed, double stageSuccessRate, int retries, int fallbacks,
                      int rollbacks, int invalidations, Long meanTimeToRecoverMs, long endToEndMs,
                      long waitingForHumanMs) {

    public static Metrics from(List<Event> events) {
        int succeeded = 0;
        int failed = 0;
        int retries = 0;
        int fallbacks = 0;
        int rollbacks = 0;
        int invalidations = 0;
        long recoveryMs = 0;
        int recoveries = 0;
        long waitingMs = 0;
        Instant waitingSince = null;
        Map<String, Instant> brokenSince = new HashMap<>();
        for (Event event : events) {
            if (waitingSince != null && event.type() != Type.WAITING_FOR_HUMAN) {
                waitingMs += Duration.between(waitingSince, event.at()).toMillis();
                waitingSince = null;
            }
            switch (event.type()) {
                case STAGE_SUCCEEDED -> {
                    succeeded++;
                    Instant since = brokenSince.remove(event.stage());
                    if (since != null) {
                        recoveryMs += Duration.between(since, event.at()).toMillis();
                        recoveries++;
                    }
                }
                case STAGE_FAILED -> {
                    failed++;
                    brokenSince.putIfAbsent(event.stage(), event.at());
                }
                case ATTEMPT_FAILED -> {
                    brokenSince.putIfAbsent(event.stage(), event.at());
                    if ("true".equals(event.details().get("retry"))) {
                        retries++;
                    }
                }
                case FALLBACK_USED -> fallbacks++;
                case ROLLED_BACK -> rollbacks++;
                case INVALIDATED -> invalidations++;
                case WAITING_FOR_HUMAN -> waitingSince = waitingSince == null ? event.at() : waitingSince;
                default -> { }
            }
        }
        int finished = succeeded + failed;
        return new Metrics(succeeded, failed, finished == 0 ? 0 : (double) succeeded / finished, retries, fallbacks,
                rollbacks, invalidations, recoveries == 0 ? null : recoveryMs / recoveries,
                events.isEmpty() ? 0 : Duration.between(events.getFirst().at(), events.getLast().at()).toMillis(),
                waitingMs);
    }
}
