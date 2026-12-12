package com.vendora.company.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// Null or blank fields stay unchanged.
public record CompanyAdminPatch(
        @Size(max = 120, message = "{validation.maxLength}") String name,

        @Size(max = 120, message = "{validation.maxLength}") String nameEn,

        @Pattern(regexp = "0[0-9]{8,9}", message = "{validation.pattern.phone}")
        String phone,

        @Size(max = 500, message = "{validation.maxLength}") String address,

        @Pattern(regexp = "[0-9]{13}", message = "{validation.pattern.taxId}")
        String taxId,

        @Pattern(regexp = "th|en", message = "{validation.oneOf}")
        String defaultLocale,

        @Pattern(regexp = "RETAIL_QUEUE|DINE_IN_TABLE", message = "{validation.oneOf}")
        String shopType) {

    public CompanyAdminPatch {
        name = Text.trimToNull(name);
        nameEn = Text.trimToNull(nameEn);
        phone = Text.trimToNull(phone);
        address = Text.trimToNull(address);
        taxId = Text.trimToNull(taxId);
        defaultLocale = Text.trimToNull(defaultLocale);
        shopType = Text.trimToNull(shopType);
    }
}
