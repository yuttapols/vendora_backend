package com.vendora.auth.dto;

import jakarta.validation.constraints.Size;

// Native clients only; browsers use the cookie.
public record RefreshRequest(
        @Size(max = 200, message = "{validation.maxLength}") String refreshToken) {

    @Override
    public String toString() {
        return "RefreshRequest[***]";
    }
}
