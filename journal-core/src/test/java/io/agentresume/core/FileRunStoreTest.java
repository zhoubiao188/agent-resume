package io.agentresume.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileRunStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void appendReloadAndFoldSteps() {
        FileRunStore store = new FileRunStore(tempDir);
        RunMeta meta = new RunMeta("run-abc123", "ORDER-1001", "alice", 29900, "用户申请退款", "DURABLE", Instant.now());
        store.createRun(meta);

        StepRecord intent = StepRecord.intent("s2-refund", "refund_order",
                Map.of("orderId", "ORDER-1001"), "idem_1", Instant.now());
        store.appendStep(meta.runId(), 0, intent);
        store.appendStep(meta.runId(), 0, StepRecord.result(intent, true,
                "{\"refundId\":\"R1\"}", false, null, Instant.now()));

        FileRunStore reopened = new FileRunStore(tempDir);
        StepFold fold = reopened.fold(meta.runId());

        assertThat(fold.steps()).hasSize(1);
        assertThat(fold.hasResult("s2-refund")).isTrue();
        assertThat(fold.byId("s2-refund")).get()
                .extracting(StepRecord::ok, StepRecord::replayed)
                .containsExactly(true, false);
        assertThat(reopened.meta(meta.runId()).orderId()).isEqualTo("ORDER-1001");
    }

    @Test
    void eventSequenceIsMonotonicAcrossReloads() {
        FileRunStore store = new FileRunStore(tempDir);
        store.createRun(new RunMeta("run-abc123", "ORDER-1001", "alice", 29900, "r", "DURABLE", Instant.now()));

        RunEvent first = store.appendEvent("run-abc123", 0, "run.started", null, "start", Map.of());
        RunEvent second = store.appendEvent("run-abc123", 0, "tool.intent", "s1", "query", Map.of());

        FileRunStore reopened = new FileRunStore(tempDir);
        RunEvent third = reopened.appendEvent("run-abc123", 0, "tool.result", "s1", "ok", Map.of());

        assertThat(first.seq()).isEqualTo(1);
        assertThat(second.seq()).isEqualTo(2);
        assertThat(third.seq()).isEqualTo(3);
        assertThat(reopened.lastSeq("run-abc123")).isEqualTo(3);
    }

    @Test
    void eventsAfterReplaysOnlyNewerFrames() {
        FileRunStore store = new FileRunStore(tempDir);
        store.createRun(new RunMeta("run-abc123", "ORDER-1001", "alice", 29900, "r", "DURABLE", Instant.now()));
        for (int i = 0; i < 10; i++) {
            store.appendEvent("run-abc123", 0, "tick", null, "tick " + i, Map.of("i", i));
        }

        List<RunEvent> replay = store.eventsAfter("run-abc123", 4);

        assertThat(replay).hasSize(6);
        assertThat(replay).extracting(RunEvent::seq).containsExactly(5L, 6L, 7L, 8L, 9L, 10L);
        assertThat(replay.get(0).data()).containsEntry("i", 4);
    }

    @Test
    void malformedTailLineDoesNotBreakRecovery() throws Exception {
        FileRunStore store = new FileRunStore(tempDir);
        store.createRun(new RunMeta("run-abc123", "ORDER-1001", "alice", 29900, "r", "DURABLE", Instant.now()));
        store.appendEvent("run-abc123", 0, "run.started", null, "start", Map.of());

        Files.writeString(tempDir.resolve("runs/run-abc123/events.jsonl"),
                "{\"seq\":2,\"runId\":\"run-abc123\"", StandardOpenOption.APPEND);

        assertThat(store.eventsAfter("run-abc123", 0)).hasSize(1);
        RunEvent next = store.appendEvent("run-abc123", 0, "run.resumed", null, "resume", Map.of());
        assertThat(next.seq()).isEqualTo(2);
        assertThat(store.lastSeq("run-abc123")).isEqualTo(2);
    }

    @Test
    void staleFencingTokenIsRejected() {
        FileRunStore store = new FileRunStore(tempDir);
        store.createRun(new RunMeta("run-abc123", "ORDER-1001", "alice", 29900, "r", "DURABLE", Instant.now()));

        assertThatThrownBy(() -> store.appendEvent("run-abc123", 1, "run.started", null, "x", Map.of()))
                .isInstanceOf(StaleLeaseException.class)
                .hasMessageContaining("supplied=1");
    }
}
