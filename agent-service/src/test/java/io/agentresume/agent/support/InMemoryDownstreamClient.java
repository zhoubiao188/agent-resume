package io.agentresume.agent.support;

import io.agentresume.agent.downstream.DownstreamClient;
import io.agentresume.agent.downstream.NotificationDto;
import io.agentresume.agent.downstream.OrderDto;
import io.agentresume.agent.downstream.RefundDto;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class InMemoryDownstreamClient implements DownstreamClient {

    private final Map<String, OrderDto> orders = new ConcurrentHashMap<>();
    private final Map<String, RefundDto> refundsByKey = new ConcurrentHashMap<>();
    private final List<RefundDto> refunds = new CopyOnWriteArrayList<>();
    private final Map<String, NotificationDto> notificationsByKey = new ConcurrentHashMap<>();
    private final List<NotificationDto> notifications = new CopyOnWriteArrayList<>();
    private final List<String> refundKeys = new CopyOnWriteArrayList<>();

    public InMemoryDownstreamClient() {
        orders.put("ORDER-1001", new OrderDto("ORDER-1001", "alice", 29900, "PAID", "机械键盘"));
        orders.put("ORDER-1002", new OrderDto("ORDER-1002", "bob", 49900, "PAID", "降噪耳机"));
        orders.put("ORDER-1003", new OrderDto("ORDER-1003", "carol", 129900, "PAID", "显示器"));
    }

    @Override
    public OrderDto order(String orderId) {
        OrderDto order = orders.get(orderId);
        if (order == null) {
            throw new IllegalArgumentException("unknown order " + orderId);
        }
        return order;
    }

    @Override
    public synchronized RefundDto refund(String orderId, long amountCents, String reason, String idempotencyKey) {
        refundKeys.add(idempotencyKey);
        RefundDto existing = refundsByKey.get(idempotencyKey);
        if (existing != null) {
            return new RefundDto(existing.refundId(), existing.orderId(), existing.amountCents(),
                    existing.reason(), existing.idempotencyKey(), true, existing.createdAt());
        }
        RefundDto record = new RefundDto("rf_" + UUID.randomUUID().toString().substring(0, 8),
                orderId, amountCents, reason, idempotencyKey, false, Instant.now());
        refundsByKey.put(idempotencyKey, record);
        refunds.add(record);
        return record;
    }

    @Override
    public synchronized NotificationDto notify(String user, String message, String idempotencyKey) {
        NotificationDto existing = notificationsByKey.get(idempotencyKey);
        if (existing != null) {
            return new NotificationDto(existing.notificationId(), existing.user(), existing.message(),
                    existing.idempotencyKey(), true, existing.createdAt());
        }
        NotificationDto record = new NotificationDto("nt_" + UUID.randomUUID().toString().substring(0, 8),
                user, message, idempotencyKey, false, Instant.now());
        notificationsByKey.put(idempotencyKey, record);
        notifications.add(record);
        return record;
    }

    @Override
    public List<RefundDto> refunds() {
        return List.copyOf(refunds);
    }

    @Override
    public List<NotificationDto> notifications() {
        return List.copyOf(notifications);
    }

    public int refundCalls() {
        return refundKeys.size();
    }

    public List<String> refundKeys() {
        return List.copyOf(refundKeys);
    }

    public synchronized void reset() {
        refundsByKey.clear();
        refunds.clear();
        notificationsByKey.clear();
        notifications.clear();
        refundKeys.clear();
    }
}
