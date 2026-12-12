package com.vendora.catalog.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// id is set for an option that already exists on this group; left out for a new one.
public record OptionRequest(
        Long id,

        @NotBlank(message = "{validation.required}")
        @Size(max = 60, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String name,

        @Size(max = 60, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String nameEn,

        // BR-P4
        @NotNull(message = "{validation.required}")
        @Min(value = 0, message = "{validation.min}")
        @Max(value = 10_000_000, message = "{validation.max}")
        Long priceDeltaSatang,

        Boolean available) {

    public OptionRequest {
        name = Text.trimToNull(name);
        nameEn = Text.trimToNull(nameEn);
    }
}
