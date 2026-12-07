package io.agentresume.agent.tool;

import io.agentresume.agent.domain.ToolContext;
import io.agentresume.agent.domain.ToolResult;
import io.agentresume.agent.downstream.DownstreamClient;
import io.agentresume.agent.downstream.NotificationDto;
import io.agentresume.core.JsonCodec;
import org.springframework.stereotype.Component;

@Component
public class NotifyUserTool implements AgentTool {

    private final DownstreamClient downstream;

    public NotifyUserTool(DownstreamClient downstream) {
        this.downstream = downstream;
    }

    @Override
    public String name() {
        return "notify_user";
    }

    @Override
    public boolean sideEffecting() {
        return true;
    }

    @Override
    public ToolResult execute(ToolContext context) {
        String user = Args.str(context.intent().args(), "user");
        String message = Args.str(context.intent().args(), "message");
        NotificationDto notification = downstream.notify(user, message, context.attemptKey());
        return ToolResult.ok(JsonCodec.write(notification), notification.replayed());
    }
}
