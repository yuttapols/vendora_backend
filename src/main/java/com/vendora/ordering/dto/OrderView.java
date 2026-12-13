package com.vendora.ordering.dto;

import java.time.Instant;
import java.util.List;

// Seen by anyone with the link: never add the customer's name, phone, email or an internal id.
public record OrderView(
        String publicToken,
        String channel,
        String queueNo,
        String tableName,
        Integer roundNo,
        String status,
        long subtotalSatang,
        String note,
        String cancelledReason,
        Instant placedAt,
        Instant acceptedAt,
        Instant readyAt,
        Instant finishedAt,
        Instant cancelledAt,
        boolean canCancel,
        List<OrderItemDto> items) {}
