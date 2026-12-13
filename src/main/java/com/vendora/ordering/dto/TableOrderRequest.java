package com.vendora.ordering.dto;

import com.vendora.common.web.Text;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public record TableOrderRequest(
        @NotEmpty(message = "{validation.required}")
        List<@NotNull(message = "{validation.required}") @Valid OrderItemRequest> items,

        @Size(max = 200, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String note) {

    public TableOrderRequest {
        note = Text.trimToNull(note);
    }
}
