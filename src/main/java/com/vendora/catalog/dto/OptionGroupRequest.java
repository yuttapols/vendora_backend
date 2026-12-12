package com.vendora.catalog.dto;

import com.vendora.common.web.Text;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

// id is set for a group that already exists on this product. min <= max <= options is checked by the service.
public record OptionGroupRequest(
        Long id,

        @NotBlank(message = "{validation.required}")
        @Size(max = 60, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String name,

        @Size(max = 60, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String nameEn,

        @NotNull(message = "{validation.required}")
        @Min(value = 0, message = "{validation.min}")
        @Max(value = 30, message = "{validation.max}")
        Integer minSelect,

        @NotNull(message = "{validation.required}")
        @Min(value = 1, message = "{validation.min}")
        @Max(value = 30, message = "{validation.max}")
        Integer maxSelect,

        @NotNull(message = "{validation.required}") @Size(min = 1, max = 30, message = "{validation.size}")
        List<@NotNull @Valid OptionRequest> options) {

    public OptionGroupRequest {
        name = Text.trimToNull(name);
        nameEn = Text.trimToNull(nameEn);
    }
}
