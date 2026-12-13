package com.vendora.payment.dto;

import jakarta.validation.constraints.NotNull;

// P4: the version of the payment the staff saw (BR-PM8).
public record PaymentVersionRequest(
        @NotNull(message = "{validation.required}") Integer version) {}
