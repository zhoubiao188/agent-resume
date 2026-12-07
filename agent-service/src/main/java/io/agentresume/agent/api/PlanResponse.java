package io.agentresume.agent.api;

import io.agentresume.agent.domain.PlanStep;

import java.util.List;

public record PlanResponse(
        List<PlanStep> steps,
        List<String> modes,
        String defaultDurability
) {
}
