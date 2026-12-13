package com.vendora.ordering.dto;

import java.time.Instant;
import java.util.List;

// A bill for the back office, without its payments: the payment module adds them (design ITER4 §3.4 P9).
// orders are oldest first.
public record AdminBillView(
        long id,
        int version,
        String billType,
        Long tableId,
        String tableName,
        String status,
        String paymentStatus,
        String preferredPaymentMethod,
        long subtotalSatang,
        long discountSatang,
        long totalSatang,
        Instant openedAt,
        Instant billRequestedAt,
        Instant paidAt,
        Instant closedAt,
        String voidReason,
        List<AdminOrderRow> orders) {}
