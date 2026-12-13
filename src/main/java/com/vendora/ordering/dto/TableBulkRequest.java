package com.vendora.ordering.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// Names are "{prefix}{n}". A space at the end of the prefix is kept: "Table " gives "Table 1".
public record TableBulkRequest(
        @Size(max = 20, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String prefix,

        @Min(value = 1, message = "{validation.min}") @Max(value = 999, message = "{validation.max}")
        Integer startAt,

        @NotNull(message = "{validation.notNull}")
        @Min(value = 1, message = "{validation.min}")
        @Max(value = 50, message = "{validation.max}")
        Integer count,

        @Min(value = 1, message = "{validation.min}") @Max(value = 50, message = "{validation.max}")
        Integer seats) {

    public TableBulkRequest {
        prefix = prefix == null ? "" : prefix.stripLeading();
        startAt = startAt == null ? 1 : startAt;
    }
}
