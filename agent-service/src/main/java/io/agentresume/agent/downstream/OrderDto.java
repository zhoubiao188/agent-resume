package io.agentresume.agent.downstream;

public record OrderDto(
        String orderId,
        String user,
        long amountCents,
        String status,
        String item
) {
}
