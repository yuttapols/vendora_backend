package com.vendora.ordering.dto;

import jakarta.validation.constraints.Pattern;

public record RequestBillRequest(
        @Pattern(regexp = "CASH|PROMPTPAY|BANK_TRANSFER", message = "{validation.oneOf}")
        String paymentMethod) {}
