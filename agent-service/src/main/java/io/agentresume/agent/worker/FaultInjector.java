package io.agentresume.agent.worker;

import io.agentresume.agent.config.AgentProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Crash points are explicit because "kill the process and hope" is not a test
 * strategy. AFTER_TOOL is the dangerous window: the downstream side effect has
 * happened, but the result has not reached the journal yet.
 */
@Component
public class FaultInjector {

    private static final Logger log = LoggerFactory.getLogger(FaultInjector.class);

    public enum CrashMode {
        BEFORE_TOOL,
        AFTER_TOOL,
        AFTER_RESULT
    }

    public record CrashPlan(String stepId, CrashMode mode, boolean hard) {
    }

    private final Map<String, CrashPlan> armed = new ConcurrentHashMap<>();
    private final Set<String> configCrashed = ConcurrentHashMap.newKeySet();
    private final CrashPlan configPlan;

    public FaultInjector(AgentProperties properties) {
        AgentProperties.Demo demo = properties.demo();
        this.configPlan = demo.crashStep() == null || demo.crashStep().isBlank()
                ? null
                : new CrashPlan(demo.crashStep().trim(), parse(demo.crashMode()), demo.hardCrash());
        if (configPlan != null) {
            log.warn("hard-coded crash plan enabled: {} {} hard={}",
                    configPlan.stepId(), configPlan.mode(), configPlan.hard());
        }
    }

    public void arm(String runId, String stepId, String mode, boolean hard) {
        if (stepId == null || stepId.isBlank()) {
            return;
        }
        armed.put(runId, new CrashPlan(stepId.trim(), parse(mode), hard));
    }

    public void maybeCrash(String runId, String stepId, CrashMode mode) {
        CrashPlan plan = armed.get(runId);
        if (plan != null) {
            if (plan.stepId().equals(stepId) && plan.mode() == mode) {
                armed.remove(runId);
                crash(plan);
            }
            return;
        }
        if (configPlan != null
                && !configCrashed.contains(runId)
                && configPlan.stepId().equals(stepId)
                && configPlan.mode() == mode) {
            configCrashed.add(runId);
            crash(configPlan);
        }
    }

    private static void crash(CrashPlan plan) {
        if (plan.hard()) {
            // Simulates SIGKILL: no finally block, no lease release, no final
            // event. The OS releases the file lock; the journal keeps the
            // dangling INTENT.
            Runtime.getRuntime().halt(137);
        }
        throw new SimulatedCrashException("simulated crash at " + plan.stepId() + " " + plan.mode());
    }

    private static CrashMode parse(String value) {
        if (value == null || value.isBlank()) {
            return CrashMode.AFTER_TOOL;
        }
        try {
            return CrashMode.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return CrashMode.AFTER_TOOL;
        }
    }
}
