package io.agentresume.agent.domain;

public record PlanStep(
        String id,
        String title,
        String tool,
        String description
) {
}
