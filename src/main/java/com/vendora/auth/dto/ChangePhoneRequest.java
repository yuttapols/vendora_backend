package com.vendora.auth.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ChangePhoneRequest(
        @NotBlank(message = "{validation.required}")
        @Pattern(regexp = "0[0-9]{8,9}", message = "{validation.pattern.phone}")
        String phone,

        @NotBlank(message = "{validation.required}") @Size(max = 200, message = "{validation.maxLength}")
        String currentPassword) {

    public ChangePhoneRequest {
        phone = Text.trimToNull(phone);
    }

    @Override
    public String toString() {
        return "ChangePhoneRequest[***]";
    }
}
