package io.agentresume.agent.api;

public class RunNotFoundException extends RuntimeException {

    public RunNotFoundException(String runId) {
        super("run not found: " + runId);
    }
}
