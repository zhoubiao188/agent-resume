package io.agentresume.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import io.agentresume.agent.domain.ToolContext;
import io.agentresume.agent.domain.ToolResult;
import io.agentresume.core.JsonCodec;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class FinalAnswerTool implements AgentTool {

    @Override
    public String name() {
        return "final_answer";
    }

    @Override
    public boolean sideEffecting() {
        return false;
    }

    @Override
    public ToolResult execute(ToolContext context) {
        JsonNode refund = context.resultJson("s2-refund")
                .map(JsonCodec::tree).orElse(null);
        JsonNode notification = context.resultJson("s3-notify")
                .map(JsonCodec::tree).orElse(null);

        String refundId = refund == null ? "unknown" : refund.path("refundId").asText("unknown");
        String orderId = context.meta().orderId();
        String summary = "订单 " + orderId + " 已退款 " + yuan(context.meta().amountCents())
                + " 元（退款单 " + refundId + "），并已通知用户 " + context.meta().user() + "。";

        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("summary", summary);
        answer.put("orderId", orderId);
        answer.put("refund", refund);
        answer.put("notification", notification);
        return ToolResult.ok(JsonCodec.write(answer), false);
    }

    private static String yuan(long cents) {
        return String.format("%.2f", cents / 100.0);
    }
}
