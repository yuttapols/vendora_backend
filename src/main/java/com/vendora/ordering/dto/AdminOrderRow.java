package com.vendora.ordering.dto;

import java.time.Instant;
import java.util.List;

// itemCount is the number of dishes (sum of quantities), not of lines. The times and items are for the order
// board, which shows every dish of every open order without asking for each one.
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
        Instant placedAt,
        Instant acceptedAt,
        Instant readyAt,
        Instant finishedAt,
        String note,
        List<OrderItemDto> items) {

    public AdminOrderRow withItems(List<OrderItemDto> lines) {
        return new AdminOrderRow(
                id,
                version,
                billId,
                channel,
                queueNo,
                tableName,
                roundNo,
                status,
                guestName,
                subtotalSatang,
                itemCount,
                paymentStatus,
                preferredPaymentMethod,
                placedAt,
                acceptedAt,
                readyAt,
                finishedAt,
                note,
                lines);
    }
}
