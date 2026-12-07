package io.agentresume.agent.tool;

import io.agentresume.agent.domain.ToolContext;
import io.agentresume.agent.domain.ToolResult;

public interface AgentTool {

    String name();

    boolean sideEffecting();

    ToolResult execute(ToolContext context);
}
