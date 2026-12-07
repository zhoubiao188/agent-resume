package io.agentresume.downstream;

import jakarta.validation.constraints.NotBlank;

public record NotificationRequest(
        @NotBlank String user,
        @NotBlank String message
) {
}
