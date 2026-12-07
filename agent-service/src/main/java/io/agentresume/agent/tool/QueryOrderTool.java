package io.agentresume.agent.tool;

import io.agentresume.agent.domain.ToolContext;
import io.agentresume.agent.domain.ToolResult;
import io.agentresume.agent.downstream.DownstreamClient;
import io.agentresume.agent.downstream.OrderDto;
import io.agentresume.core.JsonCodec;
import org.springframework.stereotype.Component;

@Component
public class QueryOrderTool implements AgentTool {

    private final DownstreamClient downstream;

    public QueryOrderTool(DownstreamClient downstream) {
        this.downstream = downstream;
    }

    @Override
    public String name() {
        return "query_order";
    }

    @Override
    public boolean sideEffecting() {
        return false;
    }

    @Override
    public ToolResult execute(ToolContext context) {
        String orderId = Args.str(context.intent().args(), "orderId");
        OrderDto order = downstream.order(orderId);
        return ToolResult.ok(JsonCodec.write(order), false);
    }
}
