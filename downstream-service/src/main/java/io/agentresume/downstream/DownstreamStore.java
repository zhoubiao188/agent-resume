package io.agentresume.downstream;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The downstream is the last line of defense. It deduplicates by the key the
 * caller supplies, so even an agent that lost its journal cannot refund twice.
 */
@Component
public class DownstreamStore {

    private final Map<String, RefundRecord> refundsByKey = new ConcurrentHashMap<>();
    private final List<RefundRecord> refunds = new CopyOnWriteArrayList<>();
    private final Map<String, NotificationRecord> notificationsByKey = new ConcurrentHashMap<>();
    private final List<NotificationRecord> notifications = new CopyOnWriteArrayList<>();
    private final JsonlLog<RefundRecord> refundLog;
    private final JsonlLog<NotificationRecord> notificationLog;

    public DownstreamStore(@Value("${downstream.data-dir:./data/downstream}") String dataDir,
                           ObjectMapper mapper) {
        Path dir = Path.of(dataDir);
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new IllegalStateException("cannot create downstream data dir " + dir, e);
        }
        this.refundLog = new JsonlLog<>(dir.resolve("refunds.jsonl"), mapper, RefundRecord.class);
        this.notificationLog = new JsonlLog<>(dir.resolve("notifications.jsonl"), mapper, NotificationRecord.class);

        for (RefundRecord record : refundLog.readAll()) {
            if (refundsByKey.putIfAbsent(record.idempotencyKey(), record) == null) {
                refunds.add(record);
            }
        }
        for (NotificationRecord record : notificationLog.readAll()) {
            if (notificationsByKey.putIfAbsent(record.idempotencyKey(), record) == null) {
                notifications.add(record);
            }
        }
    }

    public synchronized RefundRecord refund(String idempotencyKey, RefundRequest request) {
        RefundRecord existing = refundsByKey.get(idempotencyKey);
        if (existing != null) {
            if (!existing.orderId().equals(request.orderId())
                    || existing.amountCents() != request.amountCents()
                    || !existing.reason().equals(request.reason())) {
                throw new IdempotencyConflictException(idempotencyKey);
            }
            return existing.asReplay();
        }
        RefundRecord record = new RefundRecord(
                "rf_" + UUID.randomUUID().toString().substring(0, 12),
                request.orderId(), request.amountCents(), request.reason(),
                idempotencyKey, false, Instant.now());
        refundsByKey.put(idempotencyKey, record);
        refunds.add(record);
        refundLog.append(record);
        return record;
    }

    public synchronized NotificationRecord notify(String idempotencyKey, NotificationRequest request) {
        NotificationRecord existing = notificationsByKey.get(idempotencyKey);
        if (existing != null) {
            if (!existing.user().equals(request.user()) || !existing.message().equals(request.message())) {
                throw new IdempotencyConflictException(idempotencyKey);
            }
            return existing.asReplay();
        }
        NotificationRecord record = new NotificationRecord(
                "nt_" + UUID.randomUUID().toString().substring(0, 12),
                request.user(), request.message(), idempotencyKey, false, Instant.now());
        notificationsByKey.put(idempotencyKey, record);
        notifications.add(record);
        notificationLog.append(record);
        return record;
    }

    public List<RefundRecord> refunds() {
        return List.copyOf(refunds);
    }

    public List<NotificationRecord> notifications() {
        return List.copyOf(notifications);
    }
}
