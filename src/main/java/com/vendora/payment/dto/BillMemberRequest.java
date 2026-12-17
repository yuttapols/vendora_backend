package com.vendora.payment.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

// BL1 (design ITER6 §6.2). customerId null takes the member off the bill.
public record BillMemberRequest(
        @Positive(message = "{validation.min}") Long customerId,
        @NotNull(message = "{validation.required}") Integer version) {}
