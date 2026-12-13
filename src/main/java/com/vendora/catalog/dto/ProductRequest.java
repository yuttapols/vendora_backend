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

// Used by POST and PUT. version is required on PUT only. Stock is not here: it changes only through
// the stock endpoints so every change has a movement (BR-S5).
public record ProductRequest(
        @NotNull(message = "{validation.required}") Long categoryId,

        @NotBlank(message = "{validation.required}")
        @Size(max = 100, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String name,

        @Size(max = 100, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String nameEn,

        @Size(max = 500, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String description,

        @Size(max = 500, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String descriptionEn,

        @Pattern(regexp = "[A-Za-z0-9._-]{1,40}", message = "{validation.oneOf}")
        String sku,

        @NotNull(message = "{validation.required}")
        @Min(value = 0, message = "{validation.min}")
        @Max(value = 10_000_000, message = "{validation.max}")
        Long priceSatang,

        // The price before a markdown; null when the product is not marked down. Must be above priceSatang.
        @Max(value = 10_000_000, message = "{validation.max}")
        Long fullPriceSatang,

        Boolean available,
        Boolean trackStock,

        @Min(value = 0, message = "{validation.min}") @Max(value = 100_000, message = "{validation.max}")
        Integer lowStockThreshold,

        @Min(value = 0, message = "{validation.min}") @Max(value = 100_000, message = "{validation.max}")
        Integer sortOrder,

        Integer version,

        // POST only; PUT ignores it (use PUT /option-groups).
        @Size(max = 20, message = "{validation.size}") List<@NotNull @Valid OptionGroupRequest> optionGroups) {

    public ProductRequest {
        name = Text.trimToNull(name);
        nameEn = Text.trimToNull(nameEn);
        description = Text.trimToNull(description);
        descriptionEn = Text.trimToNull(descriptionEn);
        sku = Text.trimToNull(sku);
    }
}
