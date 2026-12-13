package com.vendora.company.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.List;

public record PaymentSettingsDto(
        @NotNull(message = "{validation.notNull}") Boolean cashEnabled,

        @NotNull(message = "{validation.notNull}") Boolean promptpayEnabled,

        @Pattern(regexp = "0[0-9]{9}|[0-9]{13}", message = "{validation.pattern.promptpay}")
        String promptpayId,

        @Size(max = 120, message = "{validation.maxLength}") String promptpayAccountName,

        @NotNull(message = "{validation.notNull}") Boolean bankTransferEnabled,

        @Size(max = 10, message = "{validation.maxLength}") String bankCode,

        @Size(max = 100, message = "{validation.maxLength}") String bankName,

        @Size(max = 120, message = "{validation.maxLength}") String bankAccountName,

        @Pattern(regexp = "[0-9]{10,15}", message = "{validation.pattern.bankAccount}")
        String bankAccountNo,

        @NotNull(message = "{validation.notNull}") Boolean slipUploadEnabled) {

    public PaymentSettingsDto {
        promptpayId = Text.trimToNull(promptpayId);
        promptpayAccountName = Text.trimToNull(promptpayAccountName);
        bankCode = Text.trimToNull(bankCode);
        bankName = Text.trimToNull(bankName);
        bankAccountName = Text.trimToNull(bankAccountName);
        bankAccountNo = Text.trimToNull(bankAccountNo);
    }

    public boolean anyMethodEnabled() {
        return !enabledMethods().isEmpty();
    }

    public List<String> enabledMethods() {
        List<String> methods = new ArrayList<>();
        if (cashEnabled) {
            methods.add("CASH");
        }
        if (promptpayEnabled) {
            methods.add("PROMPTPAY");
        }
        if (bankTransferEnabled) {
            methods.add("BANK_TRANSFER");
        }
        return List.copyOf(methods);
    }

    @Override
    public String toString() {
        return "PaymentSettingsDto[***]";
    }
}
