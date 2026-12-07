package io.agentresume.agent.api;

public class RunNotResumableException extends RuntimeException {

    public RunNotResumableException(String runId, String reason) {
        super("run " + runId + " cannot be resumed: " + reason);
    }
}
