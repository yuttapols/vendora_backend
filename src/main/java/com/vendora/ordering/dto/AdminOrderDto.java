package com.vendora.ordering.dto;

import java.time.Instant;
import java.util.List;

// guestPhone and guestEmail are masked for employees (design ITER3 §2.6).
public record AdminOrderDto(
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
        Instant placedAt,
        String guestPhone,
        String guestEmail,
        String note,
        String cancelledReason,
        Instant acceptedAt,
        Instant readyAt,
        Instant finishedAt,
        Instant cancelledAt,
        String publicToken,
        List<OrderItemDto> items) {

    @Override
    public String toString() {
        return "AdminOrderDto[id=" + id + "]";
    }
}
