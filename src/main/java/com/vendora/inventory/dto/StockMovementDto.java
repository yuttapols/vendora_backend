package com.vendora.inventory.dto;

import java.time.Instant;

// createdBy is null for system changes (seed, and orders in Iteration 3 when no staff is known).
public record StockMovementDto(
        long id,
        long productId,
        String productName,
        int qtyChange,
        int qtyAfter,
        String reason,
        String note,
        Long orderId,
        Actor createdBy,
        Instant createdAt) {

    public record Actor(long id, String fullName) {}
}
