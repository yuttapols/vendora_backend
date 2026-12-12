package com.vendora.company.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResendVerificationRequest(
        @NotBlank(message = "{validation.required}")
        @Email(regexp = Text.ASCII, message = "{validation.email}")
        @Size(max = 254, message = "{validation.maxLength}")
        String email) {

    public ResendVerificationRequest {
        email = email == null ? null : email.strip();
    }
}
