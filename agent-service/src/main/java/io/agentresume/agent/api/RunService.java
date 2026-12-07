package io.agentresume.agent.api;

import io.agentresume.agent.config.AgentProperties;
import io.agentresume.agent.domain.AgentPlan;
import io.agentresume.agent.domain.DurabilityMode;
import io.agentresume.agent.domain.PlanStep;
import io.agentresume.agent.domain.RunState;
import io.agentresume.agent.worker.FaultInjector;
import io.agentresume.agent.worker.RunWorker;
import io.agentresume.core.JournalStore;
import io.agentresume.core.LeaseManager;
import io.agentresume.core.RunEvent;
import io.agentresume.core.RunLease;
import io.agentresume.core.RunMeta;
import io.agentresume.core.StepFold;
import io.agentresume.core.StepPhase;
import io.agentresume.core.StepRecord;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

@Service
public class RunService {

    private final JournalStore store;
    private final LeaseManager leases;
    private final RunWorker worker;
    private final FaultInjector faults;
    private final AgentProperties properties;
    private final ExecutorService executor;

    public RunService(JournalStore store, LeaseManager leases, RunWorker worker, FaultInjector faults,
                      AgentProperties properties,
                      @Qualifier("runExecutor") ExecutorService executor) {
        this.store = store;
        this.leases = leases;
        this.worker = worker;
        this.faults = faults;
        this.properties = properties;
        this.executor = executor;
    }

    public StartRunResponse start(StartRunRequest request) {
        String runId = "run-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        DurabilityMode mode = DurabilityMode.from(
                request.durability() == null ? properties.defaultDurability() : request.durability());
        RunMeta meta = new RunMeta(runId, request.orderId(), request.user(),
                request.amountCents(), request.reason(), mode.name(), Instant.now());
        store.createRun(meta);
        if (request.crashStep() != null && !request.crashStep().isBlank()) {
            faults.arm(runId, request.crashStep(), request.crashMode(), request.hardCrash());
        }
        submit(runId);
        return new StartRunResponse(runId);
    }

    public void resume(String runId) {
        RunView current = view(runId);
        if (current.state() == RunState.COMPLETED) {
            throw new RunNotResumableException(runId, "already completed");
        }
        if (current.leaseHeld()) {
            throw new RunBusyException(runId);
        }
        submit(runId);
    }

    public RunView view(String runId) {
        if (!store.exists(runId)) {
            throw new RunNotFoundException(runId);
        }
        RunMeta meta = store.meta(runId);
        StepFold fold = store.fold(runId);
        List<RunEvent> events = store.eventsAfter(runId, 0);
        RunState state = state(events);

        List<StepView> steps = AgentPlan.STEPS.stream().map(plan -> {
            Optional<StepRecord> record = fold.byId(plan.id());
            if (record.isEmpty()) {
                return StepView.pending(plan);
            }
            if (record.get().phase() == StepPhase.RESULT) {
                return StepView.done(plan, record.get());
            }
            return StepView.inFlight(plan, record.get());
        }).toList();

        String summary = events.stream()
                .filter(event -> "run.completed".equals(event.type()))
                .reduce((first, second) -> second)
                .map(event -> String.valueOf(event.data().getOrDefault("summary", "")))
                .orElse(null);
        String lastType = events.isEmpty() ? "none" : events.get(events.size() - 1).type();

        return new RunView(
                runId, meta.orderId(), meta.user(), meta.amountCents(), meta.reason(),
                meta.durability(), state, lastType, steps, store.lastSeq(runId),
                leases.holder(runId), leases.isHeld(runId), events.size(), summary);
    }

    public List<PlanStep> plan() {
        return AgentPlan.STEPS;
    }

    private void submit(String runId) {
        String owner = properties.owner() + "-" + UUID.randomUUID().toString().substring(0, 6);
        RunLease lease = leases.tryAcquire(runId, owner)
                .orElseThrow(() -> new RunBusyException(runId));
        try {
            executor.execute(() -> worker.run(runId, lease));
        } catch (RuntimeException e) {
            lease.close();
            throw e;
        }
    }

    private static RunState state(List<RunEvent> events) {
        if (events.isEmpty()) {
            return RunState.RUNNING;
        }
        String last = events.get(events.size() - 1).type();
        return switch (last) {
            case "run.completed" -> RunState.COMPLETED;
            case "run.failed" -> RunState.FAILED;
            case "run.interrupted" -> RunState.INTERRUPTED;
            default -> RunState.RUNNING;
        };
    }
}
