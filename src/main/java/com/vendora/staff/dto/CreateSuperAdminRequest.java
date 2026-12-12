package com.vendora.staff.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateSuperAdminRequest(
        @NotBlank(message = "{validation.required}")
        @Email(regexp = Text.ASCII, message = "{validation.email}")
        @Size(max = 254, message = "{validation.maxLength}")
        String email,

        @NotBlank(message = "{validation.required}") @Size(max = 120, message = "{validation.maxLength}")
        String fullName) {

    public CreateSuperAdminRequest {
        email = email == null ? null : email.strip();
        fullName = fullName == null ? null : fullName.strip();
    }
}
