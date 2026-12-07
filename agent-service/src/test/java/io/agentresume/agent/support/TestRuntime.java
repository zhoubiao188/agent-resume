package io.agentresume.agent.support;

import io.agentresume.agent.config.AgentProperties;
import io.agentresume.agent.domain.DurabilityMode;
import io.agentresume.agent.llm.ScriptedChatModel;
import io.agentresume.agent.tool.FinalAnswerTool;
import io.agentresume.agent.tool.NotifyUserTool;
import io.agentresume.agent.tool.QueryOrderTool;
import io.agentresume.agent.tool.RefundOrderTool;
import io.agentresume.agent.tool.ToolRegistry;
import io.agentresume.agent.worker.AgentOrchestrator;
import io.agentresume.agent.worker.FaultInjector;
import io.agentresume.agent.worker.RunEventBus;
import io.agentresume.agent.worker.RunWorker;
import io.agentresume.core.FileLeaseManager;
import io.agentresume.core.FileRunStore;
import io.agentresume.core.RunLease;
import io.agentresume.core.RunMeta;

import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

public class TestRuntime {

    public final FileRunStore store;
    public final FileLeaseManager leases;
    public final RunEventBus events;
    public final InMemoryDownstreamClient downstream = new InMemoryDownstreamClient();
    public final FaultInjector faults;
    public final RunWorker worker;

    public TestRuntime(Path dataDir) {
        this.store = new FileRunStore(dataDir);
        this.leases = new FileLeaseManager(dataDir);
        this.events = new RunEventBus(store);
        this.faults = new FaultInjector(new AgentProperties(
                dataDir.toString(), "http://localhost:9", "test", 1000, "DURABLE",
                new AgentProperties.Demo("", "AFTER_TOOL", false)));
        ToolRegistry tools = new ToolRegistry(java.util.List.of(
                new QueryOrderTool(downstream),
                new RefundOrderTool(downstream),
                new NotifyUserTool(downstream),
                new FinalAnswerTool()));
        AgentOrchestrator orchestrator = new AgentOrchestrator(
                store, events, new ScriptedChatModel(), tools, faults);
        this.worker = new RunWorker(store, events, orchestrator);
    }

    public String createRun(DurabilityMode mode) {
        String runId = "run-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        store.createRun(new RunMeta(runId, "ORDER-1001", "alice", 29900,
                "用户申请退款", mode.name(), Instant.now()));
        return runId;
    }

    public void run(String runId) {
        RunLease lease = leases.tryAcquire(runId, "test-worker").orElseThrow();
        worker.run(runId, lease);
    }

    public String lastEventType(String runId) {
        var events = store.eventsAfter(runId, 0);
        return events.isEmpty() ? "none" : events.get(events.size() - 1).type();
    }

    public boolean completed(String runId) {
        return "run.completed".equals(lastEventType(runId));
    }
}
