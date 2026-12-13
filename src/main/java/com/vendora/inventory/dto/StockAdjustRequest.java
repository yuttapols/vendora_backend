package com.vendora.inventory.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// RESTOCK: 1..100,000. ADJUST: non-zero within +-100,000 and a note (BR-S6). Rules per type are in the service.
public record StockAdjustRequest(
        @NotNull(message = "{validation.required}") @Pattern(regexp = "RESTOCK|ADJUST", message = "{validation.oneOf}")
        String type,

        @NotNull(message = "{validation.required}")
        @Min(value = -100_000, message = "{validation.min}")
        @Max(value = 100_000, message = "{validation.max}")
        Integer quantity,

        @Size(max = 200, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String note) {

    public StockAdjustRequest {
        note = Text.trimToNull(note);
    }
}
