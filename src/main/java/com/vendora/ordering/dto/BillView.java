package com.vendora.ordering.dto;

import com.vendora.ordering.model.PaymentSummary;
import java.time.Instant;
import java.util.List;

// Seen by anyone with the link: never add personal data, an internal id or account numbers.
// orders is missing in the order tracking response, which already carries the one order.
public record BillView(
        String publicToken,
        String billType,
        String tableName,
        String status,
        String paymentStatus,
        String preferredPaymentMethod,
        long subtotalSatang,
        long discountSatang,
        long totalSatang,
        Instant billRequestedAt,
        Instant openedAt,
        Instant paidAt,
        List<String> paymentMethods,
        boolean slipUploadEnabled,
        PaymentSummary payment,
        List<OrderView> orders) {}
