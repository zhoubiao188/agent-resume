package io.agentresume.downstream;

import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class OrderCatalog {

    private final Map<String, OrderView> orders = Map.of(
            "ORDER-1001", new OrderView("ORDER-1001", "alice", 29900, "PAID", "机械键盘"),
            "ORDER-1002", new OrderView("ORDER-1002", "bob", 49900, "PAID", "降噪耳机"),
            "ORDER-1003", new OrderView("ORDER-1003", "carol", 129900, "PAID", "显示器")
    );

    public OrderView get(String orderId) {
        OrderView order = orders.get(orderId);
        if (order == null) {
            throw new OrderNotFoundException(orderId);
        }
        return order;
    }
}
