package com.vendora.loyalty.dto;

import java.time.Instant;

// CU3 (design ITER6 §9.1), newest first. refLabel: the queue number or table name when it happened.
public record PointRow(
        long id,
        String type,
        int points,
        int balanceAfter,
        String refLabel,
        String note,
        String createdByName,
        Instant createdAt) {}
