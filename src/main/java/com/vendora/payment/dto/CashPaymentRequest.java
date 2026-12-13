package com.vendora.payment.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

// P7. Up to 1,000,000 baht, the bill limit (design ITER4 Q5). The amount due is the bill total, never sent.
public record CashPaymentRequest(
        @NotNull(message = "{validation.required}")
        @Min(value = 1, message = "{validation.min}")
        @Max(value = 100_000_000L, message = "{validation.max}")
        Long cashReceivedSatang) {}
