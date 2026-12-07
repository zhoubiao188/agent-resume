package io.agentresume.agent.tool;

import io.agentresume.agent.domain.ToolContext;
import io.agentresume.agent.domain.ToolResult;
import io.agentresume.agent.downstream.DownstreamClient;
import io.agentresume.agent.downstream.RefundDto;
import io.agentresume.core.JsonCodec;
import org.springframework.stereotype.Component;

@Component
public class RefundOrderTool implements AgentTool {

    private final DownstreamClient downstream;

    public RefundOrderTool(DownstreamClient downstream) {
        this.downstream = downstream;
    }

    @Override
    public String name() {
        return "refund_order";
    }

    @Override
    public boolean sideEffecting() {
        return true;
    }

    @Override
    public ToolResult execute(ToolContext context) {
        String orderId = Args.str(context.intent().args(), "orderId");
        long amountCents = Args.number(context.intent().args(), "amountCents");
        String reason = Args.str(context.intent().args(), "reason");
        RefundDto refund = downstream.refund(orderId, amountCents, reason, context.attemptKey());
        return ToolResult.ok(JsonCodec.write(refund), refund.replayed());
    }
}
