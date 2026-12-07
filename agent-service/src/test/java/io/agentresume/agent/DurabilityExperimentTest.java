package io.agentresume.agent;

import io.agentresume.agent.domain.DurabilityMode;
import io.agentresume.agent.support.TestRuntime;
import io.agentresume.core.StepRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The experiment from the article: crash in the same window, three durability
 * configurations, one observable difference — the number of refunds.
 */
class DurabilityExperimentTest {

    @TempDir
    Path tempDir;

    @Test
    void durableModeReusesTheKeyAndRefundsOnce() {
        TestRuntime runtime = new TestRuntime(tempDir);
        String runId = runtime.createRun(DurabilityMode.DURABLE);
        runtime.faults.arm(runId, "s2-refund", "AFTER_TOOL", false);

        runtime.run(runId);

        assertThat(runtime.lastEventType(runId)).isEqualTo("run.interrupted");
        assertThat(runtime.downstream.refunds()).hasSize(1);

        runtime.run(runId);

        assertThat(runtime.completed(runId)).isTrue();
        assertThat(runtime.downstream.refunds()).hasSize(1);
        assertThat(runtime.downstream.refundCalls()).isEqualTo(2);
        assertThat(runtime.store.fold(runId).byId("s2-refund")).get()
                .extracting(StepRecord::replayed).isEqualTo(true);
    }

    @Test
    void journalOnlyModeResumesAtTheRightStepButRefundsTwice() {
        TestRuntime runtime = new TestRuntime(tempDir);
        String runId = runtime.createRun(DurabilityMode.JOURNAL_ONLY);
        runtime.faults.arm(runId, "s2-refund", "AFTER_TOOL", false);

        runtime.run(runId);
        assertThat(runtime.lastEventType(runId)).isEqualTo("run.interrupted");
        assertThat(runtime.downstream.refunds()).hasSize(1);

        runtime.run(runId);

        assertThat(runtime.completed(runId)).isTrue();
        assertThat(runtime.downstream.refunds()).hasSize(2);
        assertThat(runtime.downstream.refundCalls()).isEqualTo(2);
    }

    @Test
    void naiveModeRestartsFromTheFirstStepAndRefundsTwice() {
        TestRuntime runtime = new TestRuntime(tempDir);
        String runId = runtime.createRun(DurabilityMode.NAIVE);
        runtime.faults.arm(runId, "s2-refund", "AFTER_TOOL", false);

        runtime.run(runId);
        assertThat(runtime.lastEventType(runId)).isEqualTo("run.interrupted");
        assertThat(runtime.store.fold(runId).steps()).isEmpty();

        runtime.run(runId);

        assertThat(runtime.completed(runId)).isTrue();
        assertThat(runtime.downstream.refunds()).hasSize(2);
    }

    @Test
    void crashBeforeTheToolDoesNotLeakASideEffect() {
        TestRuntime runtime = new TestRuntime(tempDir);
        String runId = runtime.createRun(DurabilityMode.DURABLE);
        runtime.faults.arm(runId, "s2-refund", "BEFORE_TOOL", false);

        runtime.run(runId);

        assertThat(runtime.lastEventType(runId)).isEqualTo("run.interrupted");
        assertThat(runtime.downstream.refunds()).isEmpty();

        runtime.run(runId);

        assertThat(runtime.completed(runId)).isTrue();
        assertThat(runtime.downstream.refunds()).hasSize(1);
    }

    @Test
    void crashAfterTheResultIsJournaledDoesNotRepeatTheCall() {
        TestRuntime runtime = new TestRuntime(tempDir);
        String runId = runtime.createRun(DurabilityMode.DURABLE);
        runtime.faults.arm(runId, "s2-refund", "AFTER_RESULT", false);

        runtime.run(runId);

        assertThat(runtime.lastEventType(runId)).isEqualTo("run.interrupted");
        assertThat(runtime.downstream.refunds()).hasSize(1);
        assertThat(runtime.store.fold(runId).hasResult("s2-refund")).isTrue();

        runtime.run(runId);

        assertThat(runtime.completed(runId)).isTrue();
        assertThat(runtime.downstream.refunds()).hasSize(1);
        assertThat(runtime.downstream.refundCalls()).isEqualTo(1);
    }
}
