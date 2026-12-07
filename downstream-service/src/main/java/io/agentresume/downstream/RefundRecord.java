package io.agentresume.downstream;

import java.time.Instant;

public record RefundRecord(
        String refundId,
        String orderId,
        long amountCents,
        String reason,
        String idempotencyKey,
        boolean replayed,
        Instant createdAt
) {

    public RefundRecord asReplay() {
        return new RefundRecord(refundId, orderId, amountCents, reason, idempotencyKey, true, createdAt);
    }
}
