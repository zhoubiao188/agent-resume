package io.agentresume.agent.worker;

import io.agentresume.agent.domain.AgentPlan;
import io.agentresume.agent.domain.DurabilityMode;
import io.agentresume.agent.domain.PlanStep;
import io.agentresume.agent.domain.ToolCall;
import io.agentresume.agent.domain.ToolContext;
import io.agentresume.agent.domain.ToolResult;
import io.agentresume.agent.llm.ChatModel;
import io.agentresume.agent.tool.ToolRegistry;
import io.agentresume.agent.worker.FaultInjector.CrashMode;
import io.agentresume.core.IdempotencyKeys;
import io.agentresume.core.JsonCodec;
import io.agentresume.core.JournalStore;
import io.agentresume.core.RunMeta;
import io.agentresume.core.StepFold;
import io.agentresume.core.StepPhase;
import io.agentresume.core.StepRecord;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class AgentOrchestrator {

    private final JournalStore store;
    private final RunEventBus events;
    private final ChatModel model;
    private final ToolRegistry tools;
    private final FaultInjector faults;

    public AgentOrchestrator(JournalStore store, RunEventBus events, ChatModel model,
                             ToolRegistry tools, FaultInjector faults) {
        this.store = store;
        this.events = events;
        this.model = model;
        this.tools = tools;
        this.faults = faults;
    }

    public void execute(String runId, long fencingToken) {
        RunMeta meta = store.meta(runId);
        DurabilityMode mode = DurabilityMode.from(meta.durability());
        StepFold fold = store.fold(runId);

        Map<String, StepRecord> completed = new LinkedHashMap<>();
        for (StepRecord record : fold.steps()) {
            if (record.phase() == StepPhase.RESULT) {
                completed.put(record.stepId(), record);
            }
        }

        for (PlanStep plan : AgentPlan.STEPS) {
            if (completed.containsKey(plan.id())) {
                continue;
            }

            StepRecord intent = fold.byId(plan.id())
                    .filter(record -> record.phase() == StepPhase.INTENT)
                    .orElse(null);

            if (intent == null) {
                ToolCall call = model.next(new ToolContext(meta, null, completed, null));
                if (!call.tool().equals(plan.tool())) {
                    throw new IllegalStateException("model chose " + call.tool()
                            + " at " + plan.id() + ", expected " + plan.tool());
                }
                String key = IdempotencyKeys.of(runId, plan.id(), call.tool(), call.arguments());
                intent = StepRecord.intent(plan.id(), call.tool(), call.arguments(), key, Instant.now());
                if (mode != DurabilityMode.NAIVE) {
                    store.appendStep(runId, fencingToken, intent);
                }
                events.append(runId, fencingToken, "tool.intent", plan.id(), plan.title(),
                        Map.of(
                                "tool", intent.tool(),
                                "args", intent.args(),
                                "idempotencyKey", intent.idempotencyKey(),
                                "durability", mode.name()
                        ));
            }

            // DURABLE reuses the key stored next to the intent. The other two
            // modes deliberately generate a new key, which is exactly what a
            // hand-rolled retry usually does.
            String attemptKey = mode == DurabilityMode.DURABLE
                    ? intent.idempotencyKey()
                    : "idem_" + UUID.randomUUID().toString().replace("-", "");

            faults.maybeCrash(runId, plan.id(), CrashMode.BEFORE_TOOL);

            ToolResult result;
            try {
                result = tools.get(intent.tool())
                        .execute(new ToolContext(meta, intent, completed, attemptKey));
            } catch (SimulatedCrashException e) {
                throw e;
            } catch (Exception e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                result = ToolResult.fail(message);
            }

            faults.maybeCrash(runId, plan.id(), CrashMode.AFTER_TOOL);

            if (!result.ok()) {
                events.append(runId, fencingToken, "tool.failed", plan.id(), plan.title(),
                        Map.of("ok", false, "error", result.error()));
                throw new AgentStepFailedException(plan.id(), result.error());
            }

            StepRecord done = StepRecord.result(intent, true, result.json(),
                    result.replayed(), null, Instant.now());
            if (mode != DurabilityMode.NAIVE) {
                store.appendStep(runId, fencingToken, done);
            }
            events.append(runId, fencingToken, "tool.result", plan.id(), plan.title(),
                    Map.of(
                            "ok", true,
                            "replayed", result.replayed(),
                            "result", JsonCodec.tree(result.json()),
                            "idempotencyKey", attemptKey,
                            "durability", mode.name()
                    ));
            completed.put(plan.id(), done);

            faults.maybeCrash(runId, plan.id(), CrashMode.AFTER_RESULT);
        }

        String summary = summary(completed);
        events.append(runId, fencingToken, "run.completed", null, summary,
                Map.of("summary", summary, "durability", mode.name(), "steps", completed.size()));
    }

    private static String summary(Map<String, StepRecord> completed) {
        StepRecord answer = completed.get("s4-answer");
        if (answer == null || answer.resultJson() == null) {
            return "运行完成";
        }
        try {
            return JsonCodec.tree(answer.resultJson()).path("summary").asText("运行完成");
        } catch (RuntimeException e) {
            return "运行完成";
        }
    }
}
