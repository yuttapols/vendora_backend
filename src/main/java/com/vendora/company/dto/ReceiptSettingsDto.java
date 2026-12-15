package com.vendora.company.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// Design ITER5 §4.1, §4.2 (ST1, ST2). paperWidth: 58 or 80 (mm), checked by CompanySettingsService (bean validation
// has no "one of" for numbers). footer: \r\n becomes \n and the text is stripped before it is checked, empty is
// null; line breaks are allowed, other control characters are not. It is shown as text only, never as HTML.
public record ReceiptSettingsDto(
        @NotNull(message = "{validation.required}") Integer paperWidth,

        @Size(max = 300, message = "{validation.maxLength}")
        @Pattern(regexp = ReceiptSettingsDto.FOOTER, message = "{validation.noControlChars}")
        String footer,

        @NotNull(message = "{validation.required}") Boolean ticketShowPrice) {

    // Any character but a control character, except the line feed.
    public static final String FOOTER = "[\\P{Cc}\\n]*";

    public ReceiptSettingsDto {
        footer = footer == null ? null : Text.trimToNull(footer.replace("\r\n", "\n"));
    }
}
