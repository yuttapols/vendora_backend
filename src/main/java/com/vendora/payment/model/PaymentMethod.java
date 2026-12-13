package com.vendora.payment.model;

import java.util.Arrays;
import java.util.Optional;

public enum PaymentMethod {
    CASH,
    PROMPTPAY,
    BANK_TRANSFER;

    // Cash is taken by the staff, never announced by the customer.
    public static Optional<PaymentMethod> transferOf(String value) {
        return Arrays.stream(values())
                .filter(m -> m != CASH && m.name().equals(value))
                .findFirst();
    }
}
