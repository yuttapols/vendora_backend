package com.vendora.ordering.dto;

import java.time.Instant;

// itemCount is the number of dishes (sum of quantities), not of lines.
public record AdminOrderRow(
        long id,
        int version,
        long billId,
        String channel,
        String queueNo,
        String tableName,
        Integer roundNo,
        String status,
        String guestName,
        long subtotalSatang,
        int itemCount,
        String paymentStatus,
        String preferredPaymentMethod,
        Instant placedAt) {}
