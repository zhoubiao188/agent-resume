package io.agentresume.core;

import java.util.List;
import java.util.Map;

public interface JournalStore {

    void createRun(RunMeta meta);

    boolean exists(String runId);

    RunMeta meta(String runId);

    void appendStep(String runId, long fencingToken, StepRecord record);

    List<StepRecord> steps(String runId);

    default StepFold fold(String runId) {
        return StepFold.from(steps(runId));
    }

    RunEvent appendEvent(String runId, long fencingToken, String type, String stepId,
                         String message, Map<String, Object> data);

    List<RunEvent> eventsAfter(String runId, long seq);

    long lastSeq(String runId);

    long currentEpoch(String runId);
}
