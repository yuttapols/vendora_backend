package com.vendora.ordering.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

// No price field on purpose: prices come from the database and anything else in the body is ignored.
public record OrderItemRequest(
        @NotNull(message = "{validation.required}") Long productId,

        @Size(max = 40, message = "{validation.size}") List<@NotNull(message = "{validation.required}") Long> optionIds,

        @NotNull(message = "{validation.required}")
        @Min(value = 1, message = "{validation.min}")
        @Max(value = 99, message = "{validation.max}")
        Integer quantity,

        @Size(max = 200, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String note) {

    public OrderItemRequest {
        optionIds = optionIds == null ? List.of() : optionIds;
        note = Text.trimToNull(note);
    }
}
