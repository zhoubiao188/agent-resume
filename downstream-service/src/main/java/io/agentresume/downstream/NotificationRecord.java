package io.agentresume.downstream;

import java.time.Instant;

public record NotificationRecord(
        String notificationId,
        String user,
        String message,
        String idempotencyKey,
        boolean replayed,
        Instant createdAt
) {

    public NotificationRecord asReplay() {
        return new NotificationRecord(notificationId, user, message, idempotencyKey, true, createdAt);
    }
}
