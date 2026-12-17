package com.vendora.payment.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// BL2 (design ITER6 §7). value: AMOUNT in satang 1..100,000,000, PERCENT 1..100 (checked by the service). The
// reason stays inside the shop.
public record ManualDiscountRequest(
        @NotNull(message = "{validation.required}") @Pattern(regexp = "AMOUNT|PERCENT", message = "{validation.oneOf}")
        String type,

        @NotNull(message = "{validation.required}")
        @Min(value = 1, message = "{validation.min}")
        @Max(value = 100_000_000L, message = "{validation.max}")
        Long value,

        @NotNull(message = "{validation.required}")
        @Size(min = 1, max = 200, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String reason,

        @NotNull(message = "{validation.required}") Integer version) {

    public ManualDiscountRequest {
        reason = Text.trimToNull(reason);
    }
}
