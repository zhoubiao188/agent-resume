package io.agentresume.agent.domain;

public record ToolResult(
        boolean ok,
        String json,
        boolean replayed,
        String error
) {

    public static ToolResult ok(String json, boolean replayed) {
        return new ToolResult(true, json, replayed, null);
    }

    public static ToolResult fail(String error) {
        return new ToolResult(false, null, false, error);
    }
}
