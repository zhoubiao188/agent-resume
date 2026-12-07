package io.agentresume.downstream;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/orders")
public class OrderController {

    private final OrderCatalog catalog;

    public OrderController(OrderCatalog catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/{orderId}")
    public OrderView get(@PathVariable String orderId) {
        return catalog.get(orderId);
    }
}
