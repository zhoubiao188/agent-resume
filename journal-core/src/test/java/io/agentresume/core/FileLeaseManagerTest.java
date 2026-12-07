package io.agentresume.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileLeaseManagerTest {

    @TempDir
    Path tempDir;

    @Test
    void secondWorkerCannotAcquireTheSameRun() {
        FileRunStore store = new FileRunStore(tempDir);
        store.createRun(new RunMeta("run-abc123", "ORDER-1001", "alice", 29900, "r", "DURABLE", Instant.now()));

        FileLeaseManager first = new FileLeaseManager(tempDir);
        FileLeaseManager second = new FileLeaseManager(tempDir);

        Optional<RunLease> lease = first.tryAcquire("run-abc123", "worker-a");

        assertThat(lease).isPresent();
        assertThat(first.isHeld("run-abc123")).isTrue();
        assertThat(first.holder("run-abc123")).isEqualTo("worker-a");
        assertThat(second.tryAcquire("run-abc123", "worker-b")).isEmpty();
    }

    @Test
    void fencingTokenIncreasesAfterReacquire() {
        FileRunStore store = new FileRunStore(tempDir);
        store.createRun(new RunMeta("run-abc123", "ORDER-1001", "alice", 29900, "r", "DURABLE", Instant.now()));

        FileLeaseManager manager = new FileLeaseManager(tempDir);
        RunLease first = manager.tryAcquire("run-abc123", "worker-a").orElseThrow();
        assertThat(first.fencingToken()).isEqualTo(1);
        store.appendEvent("run-abc123", first.fencingToken(), "run.started", null, "start", Map.of());
        first.close();

        RunLease second = manager.tryAcquire("run-abc123", "worker-b").orElseThrow();
        assertThat(second.fencingToken()).isEqualTo(2);
        assertThatThrownBy(() -> store.appendEvent("run-abc123", first.fencingToken(),
                "tool.result", "s1", "late", Map.of()))
                .isInstanceOf(StaleLeaseException.class);
        second.close();
    }

    @Test
    void leaseIsReleasedWhenWorkerCloses() {
        FileRunStore store = new FileRunStore(tempDir);
        store.createRun(new RunMeta("run-abc123", "ORDER-1001", "alice", 29900, "r", "DURABLE", Instant.now()));

        FileLeaseManager manager = new FileLeaseManager(tempDir);
        RunLease lease = manager.tryAcquire("run-abc123", "worker-a").orElseThrow();
        lease.close();

        assertThat(lease.isValid()).isFalse();
        assertThat(manager.isHeld("run-abc123")).isFalse();
        assertThat(manager.tryAcquire("run-abc123", "worker-b")).isPresent();
    }
}
