package com.vendora.ordering.model;

import java.time.Instant;

// Shown to anyone with the bill link: never add the slip itself, its URL or its image id (design ITER3 §6.2).
public record PaymentSummary(
        long id,
        String method,
        long amountSatang,
        String status,
        boolean hasSlip,
        String rejectReason,
        Instant createdAt) {}
