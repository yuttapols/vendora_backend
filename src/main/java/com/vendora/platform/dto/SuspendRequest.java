package com.vendora.platform.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SuspendRequest(
        @NotBlank(message = "{validation.required}") @Size(max = 300, message = "{validation.maxLength}")
        String reason) {

    public SuspendRequest {
        reason = reason == null ? null : reason.strip();
    }
}
