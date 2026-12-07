package io.agentresume.downstream;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record RefundRequest(
        @NotBlank String orderId,
        @Min(1) long amountCents,
        @NotBlank String reason
) {
}
