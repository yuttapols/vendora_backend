package com.vendora.ordering.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// sortOrder is used on update only; left out, the table keeps its place.
public record TableRequest(
        @NotBlank(message = "{validation.required}")
        @Size(max = 30, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String name,

        @Min(value = 1, message = "{validation.min}") @Max(value = 50, message = "{validation.max}")
        Integer seats,

        @Min(value = 0, message = "{validation.min}")
        @Max(value = TableRequest.MAX_SORT_ORDER, message = "{validation.max}")
        Integer sortOrder) {

    public static final int MAX_SORT_ORDER = 1000;

    public TableRequest {
        name = Text.trimToNull(name);
    }
}
