package com.vendora.auth.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// The phone has its own endpoint that asks for the password. Email is not editable yet: it needs a verification flow.
public record CustomerPatchRequest(
        @NotBlank(message = "{validation.required}") @Size(max = 60, message = "{validation.maxLength}")
        String displayName,

        @NotBlank(message = "{validation.required}") @Pattern(regexp = "th|en", message = "{validation.oneOf}")
        String locale) {

    public CustomerPatchRequest {
        displayName = Text.trimToNull(displayName);
    }
}
