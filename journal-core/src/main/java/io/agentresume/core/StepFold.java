package io.agentresume.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Folds the append-only step log into "latest record per step".
 */
public record StepFold(List<StepRecord> steps) {

    public static StepFold from(List<StepRecord> records) {
        Map<String, StepRecord> latest = new LinkedHashMap<>();
        for (StepRecord record : records) {
            latest.put(record.stepId(), record);
        }
        return new StepFold(List.copyOf(latest.values()));
    }

    public Optional<StepRecord> byId(String stepId) {
        return steps.stream().filter(s -> s.stepId().equals(stepId)).findFirst();
    }

    public boolean hasResult(String stepId) {
        return byId(stepId).map(s -> s.phase() == StepPhase.RESULT).orElse(false);
    }

    public Optional<StepRecord> danglingIntent() {
        return steps.stream()
                .filter(s -> s.phase() == StepPhase.INTENT)
                .findFirst();
    }

    public boolean isEmpty() {
        return steps.isEmpty();
    }
}
