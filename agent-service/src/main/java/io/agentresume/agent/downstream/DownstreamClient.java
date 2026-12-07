package io.agentresume.agent.downstream;

import java.util.List;

public interface DownstreamClient {

    OrderDto order(String orderId);

    RefundDto refund(String orderId, long amountCents, String reason, String idempotencyKey);

    NotificationDto notify(String user, String message, String idempotencyKey);

    List<RefundDto> refunds();

    List<NotificationDto> notifications();
}
