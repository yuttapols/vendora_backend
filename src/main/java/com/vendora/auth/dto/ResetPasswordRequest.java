package com.vendora.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(
        @NotBlank(message = "{validation.required}") @Size(max = 200, message = "{validation.maxLength}")
        String token,

        @NotBlank(message = "{validation.required}") @Size(max = 200, message = "{validation.maxLength}")
        String newPassword) {

    @Override
    public String toString() {
        return "ResetPasswordRequest[***]";
    }
}
