package io.agentresume.downstream;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/refunds")
public class RefundController {

    private final DownstreamStore store;

    public RefundController(DownstreamStore store) {
        this.store = store;
    }

    @PostMapping
    public RefundRecord refund(@RequestHeader("Idempotency-Key") String idempotencyKey,
                               @Valid @RequestBody RefundRequest request) {
        return store.refund(idempotencyKey, request);
    }

    @GetMapping
    public List<RefundRecord> list() {
        return store.refunds();
    }
}
