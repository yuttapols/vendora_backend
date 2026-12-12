package com.vendora.auth.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// BR-U5: phone or email, at least one (checked in CustomerAuthService).
public record CustomerRegisterRequest(
        @Pattern(regexp = "0[0-9]{8,9}", message = "{validation.pattern.phone}")
        String phone,

        @Email(regexp = Text.ASCII, message = "{validation.email}") @Size(max = 254, message = "{validation.maxLength}")
        String email,

        @NotBlank(message = "{validation.required}") @Size(max = 200, message = "{validation.maxLength}")
        String password,

        @NotBlank(message = "{validation.required}") @Size(max = 60, message = "{validation.maxLength}")
        String displayName) {

    public CustomerRegisterRequest {
        phone = Text.trimToNull(phone);
        email = Text.trimToNull(email);
        displayName = Text.trimToNull(displayName);
    }

    @Override
    public String toString() {
        return "CustomerRegisterRequest[***]";
    }
}
