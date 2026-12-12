package com.vendora.platform.dto;

import com.vendora.common.tenant.SlugPolicy;
import com.vendora.common.web.Text;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ConsoleCreateCompanyRequest(
        @NotBlank(message = "{validation.required}") @Size(max = 120, message = "{validation.maxLength}")
        String shopName,

        @NotBlank(message = "{validation.required}")
        @Pattern(regexp = SlugPolicy.REGEX, message = "{validation.pattern.slug}")
        String slug,

        @NotBlank(message = "{validation.required}")
        @Pattern(regexp = "RETAIL_QUEUE|DINE_IN_TABLE", message = "{validation.oneOf}")
        String shopType,

        @NotBlank(message = "{validation.required}") @Pattern(regexp = "th|en", message = "{validation.oneOf}")
        String locale,

        @NotBlank(message = "{validation.required}")
        @Email(regexp = Text.ASCII, message = "{validation.email}")
        @Size(max = 254, message = "{validation.maxLength}")
        String ownerEmail,

        @NotBlank(message = "{validation.required}") @Size(max = 120, message = "{validation.maxLength}")
        String ownerFullName) {

    public ConsoleCreateCompanyRequest {
        shopName = shopName == null ? null : shopName.strip();
        slug = slug == null ? null : SlugPolicy.normalize(slug);
        ownerEmail = ownerEmail == null ? null : ownerEmail.strip();
        ownerFullName = ownerFullName == null ? null : ownerFullName.strip();
    }
}
