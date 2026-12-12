package com.vendora.company.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record ThemeDto(
        @NotBlank(message = "{validation.required}")
        @Pattern(regexp = "vendora|sunset|ocean|berry|forest|plum|charcoal", message = "{validation.oneOf}")
        String preset,

        @Pattern(regexp = "#[0-9A-Fa-f]{6}", message = "{validation.pattern.hex}")
        String primaryHex) {

    public ThemeDto {
        primaryHex = Text.trimToNull(primaryHex);
    }
}
