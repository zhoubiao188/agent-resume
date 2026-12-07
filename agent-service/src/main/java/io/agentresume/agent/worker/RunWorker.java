package io.agentresume.agent.worker;

import io.agentresume.core.JournalStore;
import io.agentresume.core.RunLease;
import io.agentresume.core.RunMeta;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class RunWorker {

    private static final Logger log = LoggerFactory.getLogger(RunWorker.class);

    private final JournalStore store;
    private final RunEventBus events;
    private final AgentOrchestrator orchestrator;

    public RunWorker(JournalStore store, RunEventBus events, AgentOrchestrator orchestrator) {
        this.store = store;
        this.events = events;
        this.orchestrator = orchestrator;
    }

    public void run(String runId, RunLease lease) {
        try {
            RunMeta meta = store.meta(runId);
            boolean resumed = store.lastSeq(runId) > 0;
            events.append(runId, lease.fencingToken(),
                    resumed ? "run.resumed" : "run.started",
                    null,
                    resumed ? "从日志恢复执行" : "开始执行",
                    Map.of(
                            "durability", meta.durability(),
                            "owner", lease.owner(),
                            "epoch", lease.fencingToken()
                    ));
            orchestrator.execute(runId, lease.fencingToken());
        } catch (SimulatedCrashException e) {
            safeEvent(runId, lease, "run.interrupted", e.getMessage(),
                    Map.of("reason", "simulated_crash", "danglingStep", danglingStep(runId)));
        } catch (Exception e) {
            log.warn("run {} failed", runId, e);
            safeEvent(runId, lease, "run.failed", e.getMessage(),
                    Map.of("error", e.getClass().getSimpleName()));
        } finally {
            lease.close();
        }
    }

    private String danglingStep(String runId) {
        try {
            return store.fold(runId).danglingIntent().map(record -> record.stepId()).orElse("");
        } catch (RuntimeException e) {
            return "";
        }
    }

    private void safeEvent(String runId, RunLease lease, String type, String message,
                           Map<String, Object> data) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>(data);
            events.append(runId, lease.fencingToken(), type, null, message, payload);
        } catch (RuntimeException e) {
            log.warn("cannot append {} for run {} (lease may be gone)", type, runId, e);
        }
    }
}
