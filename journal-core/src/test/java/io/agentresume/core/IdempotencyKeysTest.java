package io.agentresume.core;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class IdempotencyKeysTest {

    @Test
    void argumentOrderDoesNotChangeTheKey() {
        Map<String, Object> first = new LinkedHashMap<>();
        first.put("orderId", "ORDER-1001");
        first.put("amountCents", 29900);
        first.put("reason", "用户申请退款");

        Map<String, Object> second = new LinkedHashMap<>();
        second.put("reason", "用户申请退款");
        second.put("amountCents", 29900);
        second.put("orderId", "ORDER-1001");

        assertThat(IdempotencyKeys.of("run-a", "s2-refund", "refund_order", first))
                .isEqualTo(IdempotencyKeys.of("run-a", "s2-refund", "refund_order", second));
    }

    @Test
    void differentStepOrArgumentsProduceDifferentKeys() {
        Map<String, Object> args = Map.of("orderId", "ORDER-1001", "amountCents", 29900);

        String base = IdempotencyKeys.of("run-a", "s2-refund", "refund_order", args);

        assertThat(IdempotencyKeys.of("run-b", "s2-refund", "refund_order", args)).isNotEqualTo(base);
        assertThat(IdempotencyKeys.of("run-a", "s3-notify", "refund_order", args)).isNotEqualTo(base);
        assertThat(IdempotencyKeys.of("run-a", "s2-refund", "notify_user", args)).isNotEqualTo(base);
        assertThat(IdempotencyKeys.of("run-a", "s2-refund", "refund_order",
                Map.of("orderId", "ORDER-1001", "amountCents", 19900))).isNotEqualTo(base);
    }

    @Test
    void nestedMapsAreCanonicalizedRecursively() {
        Map<String, Object> first = Map.of(
                "order", new LinkedHashMap<>(Map.of("id", "O1", "amount", 29900)),
                "tags", List.of("refund", "vip"));
        Map<String, Object> second = Map.of(
                "tags", List.of("refund", "vip"),
                "order", new LinkedHashMap<>(Map.of("amount", 29900, "id", "O1")));

        assertThat(IdempotencyKeys.of("run-a", "s2", "refund_order", first))
                .isEqualTo(IdempotencyKeys.of("run-a", "s2", "refund_order", second));
    }

    @Test
    void keyIsStableAndPrefixed() {
        String key = IdempotencyKeys.of("run-a", "s1", "query_order", Map.of("orderId", "ORDER-1001"));
        assertThat(key).startsWith("idem_").hasSize(69);
        assertThat(IdempotencyKeys.of("run-a", "s1", "query_order", Map.of("orderId", "ORDER-1001")))
                .isEqualTo(key);
    }
}
