package com.vendora.payment.dto;

import com.vendora.ordering.dto.AdminBillView;
import com.vendora.ordering.dto.AdminOrderRow;
import java.time.Instant;
import java.util.List;

// P7, P8, P9 (design ITER4 §3.4). orders oldest first, payments newest first.
public record AdminBill(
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
        List<String> paymentMethods,
        List<AdminOrderRow> orders,
        List<AdminPaymentRow> payments) {

    public static AdminBill of(AdminBillView b, List<String> paymentMethods, List<AdminPaymentRow> payments) {
        return new AdminBill(
                b.id(),
                b.version(),
                b.billType(),
                b.tableId(),
                b.tableName(),
                b.status(),
                b.paymentStatus(),
                b.preferredPaymentMethod(),
                b.subtotalSatang(),
                b.discountSatang(),
                b.totalSatang(),
                b.openedAt(),
                b.billRequestedAt(),
                b.paidAt(),
                b.closedAt(),
                b.voidReason(),
                paymentMethods,
                b.orders(),
                payments);
    }

    @Override
    public String toString() {
        return "AdminBill[id=" + id + "]";
    }
}
