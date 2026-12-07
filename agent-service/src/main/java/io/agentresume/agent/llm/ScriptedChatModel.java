package io.agentresume.agent.llm;

import io.agentresume.agent.domain.ToolCall;
import io.agentresume.agent.domain.ToolContext;
import io.agentresume.core.RunMeta;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Deterministic model used for the demo. The point is not the prompt; it is
 * that every decision is made against journaled facts, so a restarted worker
 * asks the same question and gets the same answer.
 */
@Component
public class ScriptedChatModel implements ChatModel {

    @Override
    public ToolCall next(ToolContext context) {
        RunMeta meta = context.meta();

        if (!context.completed().containsKey("s1-query-order")) {
            return new ToolCall("query_order", Map.of("orderId", meta.orderId()));
        }
        if (!context.completed().containsKey("s2-refund")) {
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("orderId", meta.orderId());
            args.put("amountCents", meta.amountCents());
            args.put("reason", meta.reason());
            return new ToolCall("refund_order", args);
        }
        if (!context.completed().containsKey("s3-notify")) {
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("user", meta.user());
            args.put("message", "您的订单 " + meta.orderId() + " 退款 "
                    + yuan(meta.amountCents()) + " 元已原路退回。");
            return new ToolCall("notify_user", args);
        }
        return new ToolCall("final_answer", Map.of());
    }

    static String yuan(long cents) {
        return String.format("%.2f", cents / 100.0);
    }
}
