package io.agentresume.agent.worker;

public class AgentStepFailedException extends RuntimeException {

    private final String stepId;

    public AgentStepFailedException(String stepId, String message) {
        super("step " + stepId + " failed: " + message);
        this.stepId = stepId;
    }

    public String stepId() {
        return stepId;
    }
}
