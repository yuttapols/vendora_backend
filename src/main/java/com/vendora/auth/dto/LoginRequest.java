package com.vendora.auth.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @NotBlank(message = "{validation.required}")
        @Email(regexp = Text.ASCII, message = "{validation.email}")
        @Size(max = 254, message = "{validation.maxLength}")
        String email,

        @NotBlank(message = "{validation.required}") @Size(max = 200, message = "{validation.maxLength}")
        String password) {

    public LoginRequest {
        email = email == null ? null : email.strip();
    }

    @Override
    public String toString() {
        return "LoginRequest[***]";
    }
}
