package com.vendora.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AcceptInviteRequest(
        @NotBlank(message = "{validation.required}") @Size(max = 200, message = "{validation.maxLength}")
        String token,

        @NotBlank(message = "{validation.required}") @Size(max = 120, message = "{validation.maxLength}")
        String fullName,

        @NotBlank(message = "{validation.required}") @Size(max = 200, message = "{validation.maxLength}")
        String password) {

    public AcceptInviteRequest {
        fullName = fullName == null ? null : fullName.strip();
    }

    @Override
    public String toString() {
        return "AcceptInviteRequest[***]";
    }
}
