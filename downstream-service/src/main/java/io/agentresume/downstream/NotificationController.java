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
@RequestMapping("/notifications")
public class NotificationController {

    private final DownstreamStore store;

    public NotificationController(DownstreamStore store) {
        this.store = store;
    }

    @PostMapping
    public NotificationRecord notify(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                     @Valid @RequestBody NotificationRequest request) {
        return store.notify(idempotencyKey, request);
    }

    @GetMapping
    public List<NotificationRecord> list() {
        return store.notifications();
    }
}
