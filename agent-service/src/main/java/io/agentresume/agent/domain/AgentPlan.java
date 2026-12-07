package io.agentresume.agent.domain;

import java.util.List;

public final class AgentPlan {

    public static final List<PlanStep> STEPS = List.of(
            new PlanStep("s1-query-order", "查询订单", "query_order", "只读：拿到订单金额、状态和商品"),
            new PlanStep("s2-refund", "发起退款", "refund_order", "副作用：调用下游退款，必须幂等"),
            new PlanStep("s3-notify", "通知用户", "notify_user", "副作用：发送退款到账通知，必须幂等"),
            new PlanStep("s4-answer", "生成结论", "final_answer", "纯函数：汇总退款与通知结果")
    );

    private AgentPlan() {
    }

    public static PlanStep byId(String id) {
        return STEPS.stream().filter(step -> step.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown step " + id));
    }
}
