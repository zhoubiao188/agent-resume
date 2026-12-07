package io.agentresume.agent.api;

import io.agentresume.agent.domain.RunState;

import java.util.List;

public record RunView(
        String runId,
        String orderId,
        String user,
        long amountCents,
        String reason,
        String durability,
        RunState state,
        String lastEventType,
        List<StepView> steps,
        long lastSeq,
        String leaseOwner,
        boolean leaseHeld,
        int eventCount,
        String summary
) {
}
