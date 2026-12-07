package io.agentresume.core;

import java.time.Instant;
import java.util.Map;

/**
 * A step is written twice: INTENT before the side effect, RESULT after it.
 * The gap between those two writes is the dangerous window that resume has to
 * survive. {@code idempotencyKey} is deterministic for side-effecting tools.
 */
public record StepRecord(
        String stepId,
        String tool,
        Map<String, Object> args,
        String idempotencyKey,
        StepPhase phase,
        boolean ok,
        String resultJson,
        boolean replayed,
        String error,
        Instant at
) {

    public static StepRecord intent(String stepId, String tool, Map<String, Object> args,
                                    String idempotencyKey, Instant at) {
        return new StepRecord(stepId, tool, args, idempotencyKey, StepPhase.INTENT,
                false, null, false, null, at);
    }

    public static StepRecord result(StepRecord intent, boolean ok, String resultJson,
                                    boolean replayed, String error, Instant at) {
        return new StepRecord(intent.stepId(), intent.tool(), intent.args(), intent.idempotencyKey(),
                StepPhase.RESULT, ok, resultJson, replayed, error, at);
    }
}
