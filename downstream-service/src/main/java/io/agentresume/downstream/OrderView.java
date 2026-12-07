package io.agentresume.downstream;

public record OrderView(
        String orderId,
        String user,
        long amountCents,
        String status,
        String item
) {
}
