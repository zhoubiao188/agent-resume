package io.agentresume.agent.domain;

import io.agentresume.core.RunMeta;
import io.agentresume.core.StepPhase;
import io.agentresume.core.StepRecord;

import java.util.Map;
import java.util.Optional;

public record ToolContext(
        RunMeta meta,
        StepRecord intent,
        Map<String, StepRecord> completed,
        String attemptKey
) {

    public Optional<String> resultJson(String stepId) {
        StepRecord record = completed.get(stepId);
        if (record == null || record.phase() != StepPhase.RESULT) {
            return Optional.empty();
        }
        return Optional.ofNullable(record.resultJson());
    }
}
