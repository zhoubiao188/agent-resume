package io.agentresume.agent.downstream;

import java.time.Instant;

public record RefundDto(
        String refundId,
        String orderId,
        long amountCents,
        String reason,
        String idempotencyKey,
        boolean replayed,
        Instant createdAt
) {
}
