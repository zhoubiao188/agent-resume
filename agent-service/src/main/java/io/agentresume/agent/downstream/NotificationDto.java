package io.agentresume.agent.downstream;

import java.time.Instant;

public record NotificationDto(
        String notificationId,
        String user,
        String message,
        String idempotencyKey,
        boolean replayed,
        Instant createdAt
) {
}
