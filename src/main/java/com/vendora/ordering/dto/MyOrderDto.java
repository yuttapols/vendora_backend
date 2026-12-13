package com.vendora.ordering.dto;

import java.time.Instant;

public record MyOrderDto(
        String orderPublicToken,
        String channel,
        String queueNo,
        String tableName,
        String status,
        long subtotalSatang,
        int itemCount,
        Instant placedAt) {}
