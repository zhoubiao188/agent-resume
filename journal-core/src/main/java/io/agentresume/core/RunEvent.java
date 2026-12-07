package io.agentresume.core;

import java.time.Instant;
import java.util.Map;

/**
 * A persisted SSE frame. {@code seq} is the SSE event id, which makes
 * Last-Event-ID replay exact instead of best-effort.
 */
public record RunEvent(
        long seq,
        String runId,
        String type,
        String stepId,
        String message,
        Map<String, Object> data,
        Instant at
) {
}
