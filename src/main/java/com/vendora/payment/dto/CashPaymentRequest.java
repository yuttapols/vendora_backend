package com.vendora.payment.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

// P7. Up to 1,000,000 baht, the bill limit (design ITER4 Q5). The amount due is the bill total, never sent. 0 is
// accepted for the "close bill (0)" button: a bill whose total is 0 ignores the amount and closes with NONE (design
// ITER6 §4.4); on any other bill 0 is less than the total (ER-005-003).
public record CashPaymentRequest(
        @NotNull(message = "{validation.required}")
        @Min(value = 0, message = "{validation.min}")
        @Max(value = 100_000_000L, message = "{validation.max}")
        Long cashReceivedSatang) {}
