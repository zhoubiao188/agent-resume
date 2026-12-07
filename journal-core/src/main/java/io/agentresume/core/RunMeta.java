package io.agentresume.core;

import java.time.Instant;

/**
 * Immutable run input. Everything needed to rebuild the prompt lives here, so a
 * recovered worker does not depend on the HTTP request that created the run.
 */
public record RunMeta(
        String runId,
        String orderId,
        String user,
        long amountCents,
        String reason,
        String durability,
        Instant createdAt
) {
}
