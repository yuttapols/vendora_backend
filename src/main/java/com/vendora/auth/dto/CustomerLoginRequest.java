package com.vendora.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// identifier: phone number or email.
public record CustomerLoginRequest(
        @NotBlank(message = "{validation.required}") @Size(max = 254, message = "{validation.maxLength}")
        String identifier,

        @NotBlank(message = "{validation.required}") @Size(max = 200, message = "{validation.maxLength}")
        String password) {

    @Override
    public String toString() {
        return "CustomerLoginRequest[***]";
    }
}
