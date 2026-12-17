package com.vendora.payment.model;

import java.util.Arrays;
import java.util.Optional;

public enum PaymentMethod {
    CASH,
    PROMPTPAY,
    BANK_TRANSFER,
    // Design ITER6 §4.4: a bill whose discounts cover it, closed by the server. Never sent by a client.
    NONE;

    // Cash is taken by the staff, never announced by the customer. NONE is never a transfer.
    public static Optional<PaymentMethod> transferOf(String value) {
        return Arrays.stream(values())
                .filter(m -> m != CASH && m != NONE && m.name().equals(value))
                .findFirst();
    }
}
