package io.agentresume.agent.api;

import io.agentresume.agent.domain.PlanStep;
import io.agentresume.core.StepRecord;

import java.time.Instant;

public record StepView(
        String stepId,
        String title,
        String tool,
        String description,
        String status,
        boolean ok,
        boolean replayed,
        String resultJson,
        String idempotencyKey,
        Instant startedAt,
        Instant finishedAt
) {

    public static StepView pending(PlanStep plan) {
        return new StepView(plan.id(), plan.title(), plan.tool(), plan.description(),
                "PENDING", false, false, null, null, null, null);
    }

    public static StepView inFlight(PlanStep plan, StepRecord intent) {
        return new StepView(plan.id(), plan.title(), plan.tool(), plan.description(),
                "IN_FLIGHT", false, false, null, intent.idempotencyKey(), intent.at(), null);
    }

    public static StepView done(PlanStep plan, StepRecord result) {
        return new StepView(plan.id(), plan.title(), plan.tool(), plan.description(),
                "DONE", result.ok(), result.replayed(), result.resultJson(),
                result.idempotencyKey(), null, result.at());
    }
}
