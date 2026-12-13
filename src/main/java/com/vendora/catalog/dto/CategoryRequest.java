package com.vendora.catalog.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// active may be left out on create (default true) but is required on update.
public record CategoryRequest(
        @NotBlank(message = "{validation.required}")
        @Size(max = 60, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String name,

        @Size(max = 60, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String nameEn,

        Boolean active) {

    public CategoryRequest {
        name = Text.trimToNull(name);
        nameEn = Text.trimToNull(nameEn);
    }
}
