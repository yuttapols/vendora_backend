package com.vendora.payment.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

// No amount: the server takes the total of the bill.
public record PaymentRequest(
        @NotNull(message = "{validation.required}")
        @Pattern(regexp = "PROMPTPAY|BANK_TRANSFER", message = "{validation.oneOf}")
        String method) {}
