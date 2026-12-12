package com.vendora.company.dto;

import com.vendora.common.web.Text;
import com.vendora.company.service.SlugPolicy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ProfileDto(
        @NotBlank(message = "{validation.required}") @Size(max = 120, message = "{validation.maxLength}")
        String name,

        @Size(max = 120, message = "{validation.maxLength}") String nameEn,

        @Pattern(regexp = "0[0-9]{8,9}", message = "{validation.pattern.phone}")
        String phone,

        @Size(max = 500, message = "{validation.maxLength}") String address,

        @Pattern(regexp = "[0-9]{13}", message = "{validation.pattern.taxId}")
        String taxId,

        @NotBlank(message = "{validation.required}") @Pattern(regexp = "th|en", message = "{validation.oneOf}")
        String defaultLocale,

        @NotBlank(message = "{validation.required}")
        @Pattern(regexp = SlugPolicy.REGEX, message = "{validation.pattern.slug}")
        String slug) {

    public ProfileDto {
        name = Text.trimToNull(name);
        nameEn = Text.trimToNull(nameEn);
        phone = Text.trimToNull(phone);
        address = Text.trimToNull(address);
        taxId = Text.trimToNull(taxId);
        slug = slug == null ? null : SlugPolicy.normalize(slug);
    }
}
