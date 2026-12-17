package com.vendora.ordering.dto;

import com.vendora.ordering.model.DiscountLine;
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
        List<AdminOrderRow> orders,
        // Design ITER6 §10.3: the payment module turns these into AdminBill's member and manualDiscount.
        List<DiscountLine> discounts,
        Long customerId,
        Manual manual) {

    // The special discount as the staff gave it; reason is shop-internal text.
    public record Manual(String type, long value, String reason, Long byUserId, Instant at) {}
}
