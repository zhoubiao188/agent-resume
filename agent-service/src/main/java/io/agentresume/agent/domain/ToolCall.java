package io.agentresume.agent.domain;

import java.util.Map;

public record ToolCall(String tool, Map<String, Object> arguments) {
}
