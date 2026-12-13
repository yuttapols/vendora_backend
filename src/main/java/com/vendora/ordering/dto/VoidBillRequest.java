package com.vendora.ordering.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// The customer sees the reason on the cancelled orders.
public record VoidBillRequest(
        @NotNull(message = "{validation.required}")
        @Size(max = 200, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String reason) {

    public VoidBillRequest {
        reason = Text.trimToNull(reason);
    }
}
