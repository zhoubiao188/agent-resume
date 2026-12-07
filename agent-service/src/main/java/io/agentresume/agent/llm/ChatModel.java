package io.agentresume.agent.llm;

import io.agentresume.agent.domain.ToolCall;
import io.agentresume.agent.domain.ToolContext;

/**
 * The orchestrator only depends on this boundary. Swap the scripted model for
 * an OpenAI-compatible implementation without touching durability code.
 */
public interface ChatModel {

    ToolCall next(ToolContext context);
}
