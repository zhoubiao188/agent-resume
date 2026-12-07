package io.agentresume.agent.api;

public class RunBusyException extends RuntimeException {

    public RunBusyException(String runId) {
        super("run is already owned by another worker: " + runId);
    }
}
