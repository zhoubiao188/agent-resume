package io.agentresume.agent.api;

import io.agentresume.agent.config.AgentProperties;
import io.agentresume.agent.worker.RunEventBus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@RestController
public class SseController {

    private static final Logger log = LoggerFactory.getLogger(SseController.class);
    private static final Set<String> TERMINAL = Set.of("run.completed", "run.failed", "run.interrupted");

    private final RunEventBus events;
    private final ScheduledExecutorService heartbeatExecutor;
    private final long heartbeatMs;

    public SseController(RunEventBus events,
                         @Qualifier("sseHeartbeatExecutor") ScheduledExecutorService heartbeatExecutor,
                         AgentProperties properties) {
        this.events = events;
        this.heartbeatExecutor = heartbeatExecutor;
        this.heartbeatMs = properties.sseHeartbeatMs();
    }

    @GetMapping(value = "/api/runs/{runId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable String runId,
                             @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId,
                             @RequestParam(value = "after", defaultValue = "0") long after) {
        long from = parseLastEventId(lastEventId, after);
        SseEmitter emitter = new SseEmitter(0L);
        AtomicBoolean closed = new AtomicBoolean(false);
        AtomicReference<RunEventBus.Subscription> subscriptionRef = new AtomicReference<>();
        AtomicReference<ScheduledFuture<?>> heartbeatRef = new AtomicReference<>();

        Runnable cleanup = () -> {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            ScheduledFuture<?> heartbeat = heartbeatRef.get();
            if (heartbeat != null) {
                heartbeat.cancel(false);
            }
            RunEventBus.Subscription subscription = subscriptionRef.get();
            if (subscription != null) {
                subscription.close();
            }
        };

        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(error -> cleanup.run());

        heartbeatRef.set(heartbeatExecutor.scheduleAtFixedRate(() -> {
            if (closed.get()) {
                return;
            }
            try {
                emitter.send(SseEmitter.event().comment("ping"));
            } catch (Exception e) {
                cleanup.run();
                emitter.completeWithError(e);
            }
        }, heartbeatMs, heartbeatMs, TimeUnit.MILLISECONDS));

        try {
            RunEventBus.Subscription subscription = events.subscribe(runId, from, event -> {
                try {
                    emitter.send(SseEmitter.event()
                            .id(Long.toString(event.seq()))
                            .name(event.type())
                            .data(event));
                    if (TERMINAL.contains(event.type())) {
                        emitter.complete();
                        cleanup.run();
                    }
                } catch (Exception e) {
                    log.debug("SSE client for run {} disconnected", runId, e);
                    cleanup.run();
                    emitter.completeWithError(e);
                }
            });
            subscriptionRef.set(subscription);
            if (closed.get()) {
                subscription.close();
            }
        } catch (RuntimeException e) {
            cleanup.run();
            emitter.completeWithError(e);
        }
        return emitter;
    }

    private static long parseLastEventId(String header, long fallback) {
        if (header != null && !header.isBlank()) {
            try {
                return Long.parseLong(header.trim());
            } catch (NumberFormatException ignored) {
                // fall back to the query parameter
            }
        }
        return Math.max(0, fallback);
    }
}
