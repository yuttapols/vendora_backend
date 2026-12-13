package com.vendora.payment.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// P5 reject and P6 void. The customer sees a reject reason on the bill page.
public record PaymentReasonRequest(
        @NotNull(message = "{validation.required}") Integer version,

        @NotNull(message = "{validation.required}")
        @Size(min = 1, max = 200, message = "{validation.size}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String reason) {

    public PaymentReasonRequest {
        reason = Text.trimToNull(reason);
    }
}
