package io.agentresume.downstream;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DownstreamStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void sameKeyReturnsTheOriginalRefund() {
        DownstreamStore store = new DownstreamStore(tempDir.toString(), new ObjectMapper().findAndRegisterModules());
        RefundRequest request = new RefundRequest("ORDER-1001", 29900, "用户申请退款");

        RefundRecord first = store.refund("idem_1", request);
        RefundRecord second = store.refund("idem_1", request);

        assertThat(first.replayed()).isFalse();
        assertThat(second.replayed()).isTrue();
        assertThat(second.refundId()).isEqualTo(first.refundId());
        assertThat(store.refunds()).hasSize(1);
    }

    @Test
    void sameKeyWithDifferentPayloadIsRejected() {
        DownstreamStore store = new DownstreamStore(tempDir.toString(), new ObjectMapper().findAndRegisterModules());
        store.refund("idem_1", new RefundRequest("ORDER-1001", 29900, "用户申请退款"));

        assertThatThrownBy(() -> store.refund("idem_1",
                new RefundRequest("ORDER-1001", 19900, "用户申请退款")))
                .isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void refundsSurviveRestart() {
        DownstreamStore first = new DownstreamStore(tempDir.toString(), new ObjectMapper().findAndRegisterModules());
        first.refund("idem_1", new RefundRequest("ORDER-1001", 29900, "用户申请退款"));
        first.notify("idem_2", new NotificationRequest("alice", "退款已到账"));

        DownstreamStore second = new DownstreamStore(tempDir.toString(), new ObjectMapper().findAndRegisterModules());

        assertThat(second.refunds()).hasSize(1);
        assertThat(second.refunds().get(0).orderId()).isEqualTo("ORDER-1001");
        assertThat(second.notifications()).hasSize(1);
        assertThat(second.refund("idem_1", new RefundRequest("ORDER-1001", 29900, "用户申请退款"))
                .replayed()).isTrue();
    }

    @Test
    void differentKeysStillCreateSeparateRefunds() {
        DownstreamStore store = new DownstreamStore(tempDir.toString(), new ObjectMapper().findAndRegisterModules());

        store.refund("idem_1", new RefundRequest("ORDER-1001", 29900, "用户申请退款"));
        store.refund("idem_2", new RefundRequest("ORDER-1001", 29900, "用户申请退款"));

        assertThat(store.refunds()).hasSize(2);
    }
}
