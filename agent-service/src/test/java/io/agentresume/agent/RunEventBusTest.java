package io.agentresume.agent;

import io.agentresume.agent.domain.DurabilityMode;
import io.agentresume.agent.support.TestRuntime;
import io.agentresume.core.RunLease;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class RunEventBusTest {

    @TempDir
    Path tempDir;

    @Test
    void subscriberGetsBacklogThenLiveFramesInOrder() {
        TestRuntime runtime = new TestRuntime(tempDir);
        String runId = runtime.createRun(DurabilityMode.DURABLE);
        RunLease lease = runtime.leases.tryAcquire(runId, "bus-test").orElseThrow();
        for (int i = 1; i <= 5; i++) {
            runtime.events.append(runId, lease.fencingToken(), "tick", null, "tick " + i, java.util.Map.of("i", i));
        }

        List<Long> received = new CopyOnWriteArrayList<>();
        var subscription = runtime.events.subscribe(runId, 2, event -> received.add(event.seq()));

        assertThat(received).containsExactly(3L, 4L, 5L);

        runtime.events.append(runId, lease.fencingToken(), "tick", null, "tick 6", java.util.Map.of("i", 6));

        assertThat(received).containsExactly(3L, 4L, 5L, 6L);

        subscription.close();
        runtime.events.append(runId, lease.fencingToken(), "tick", null, "tick 7", java.util.Map.of("i", 7));
        assertThat(received).containsExactly(3L, 4L, 5L, 6L);
        lease.close();
    }

    @Test
    void twoSubscribersWithDifferentOffsetsBothResumeExactly() {
        TestRuntime runtime = new TestRuntime(tempDir);
        String runId = runtime.createRun(DurabilityMode.DURABLE);
        RunLease lease = runtime.leases.tryAcquire(runId, "bus-test").orElseThrow();
        for (int i = 1; i <= 4; i++) {
            runtime.events.append(runId, lease.fencingToken(), "tick", null, "tick " + i, java.util.Map.of());
        }

        List<Long> fromZero = new CopyOnWriteArrayList<>();
        List<Long> fromThree = new CopyOnWriteArrayList<>();
        var first = runtime.events.subscribe(runId, 0, event -> fromZero.add(event.seq()));
        var second = runtime.events.subscribe(runId, 3, event -> fromThree.add(event.seq()));

        runtime.events.append(runId, lease.fencingToken(), "tick", null, "tick 5", java.util.Map.of());

        assertThat(fromZero).containsExactly(1L, 2L, 3L, 4L, 5L);
        assertThat(fromThree).containsExactly(4L, 5L);
        first.close();
        second.close();
        lease.close();
    }

    @Test
    void failingSubscriberDoesNotBreakTheOthers() {
        TestRuntime runtime = new TestRuntime(tempDir);
        String runId = runtime.createRun(DurabilityMode.DURABLE);
        RunLease lease = runtime.leases.tryAcquire(runId, "bus-test").orElseThrow();
        AtomicInteger healthyReceived = new AtomicInteger();

        runtime.events.subscribe(runId, 0, event -> {
            throw new IllegalStateException("client disconnected");
        });
        runtime.events.subscribe(runId, 0, event -> healthyReceived.incrementAndGet());

        runtime.events.append(runId, lease.fencingToken(), "tick", null, "tick 1", java.util.Map.of());
        runtime.events.append(runId, lease.fencingToken(), "tick", null, "tick 2", java.util.Map.of());

        assertThat(healthyReceived.get()).isEqualTo(2);
        lease.close();
    }
}
