package io.agentresume.agent.api;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record StartRunRequest(
        @NotBlank String orderId,
        @NotBlank String user,
        @Min(1) long amountCents,
        @NotBlank String reason,
        String durability,
        String crashStep,
        String crashMode,
        boolean hardCrash
) {
}
