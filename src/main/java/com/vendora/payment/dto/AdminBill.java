package com.vendora.payment.dto;

import com.vendora.ordering.dto.AdminBillView;
import com.vendora.ordering.dto.AdminOrderRow;
import com.vendora.ordering.model.DiscountLine;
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
        List<AdminPaymentRow> payments,
        // Design ITER6 §10.3. member: phone masked for an employee. promotion: phase 2, null until then.
        // employeeDiscountCap: for an employee only, so the dialog can say how far they may go.
        List<DiscountLine> discounts,
        BillMember member,
        ManualDiscount manualDiscount,
        Promotion promotion,
        DiscountCap employeeDiscountCap) {

    public record BillMember(long id, String displayName, String phone, int pointsBalance) {

        @Override
        public String toString() {
            return "BillMember[id=" + id + "]";
        }
    }

    // reason is shop-internal: never on a receipt or a customer page.
    public record ManualDiscount(String type, long value, String reason, String byName, Instant at) {}

    public record Promotion(String name, String code) {}

    // 0 = that cap is not used; 0 for both = no special discount by an employee.
    public record DiscountCap(long maxSatang, int maxPercent) {}

    public static AdminBill of(
            AdminBillView b,
            List<String> paymentMethods,
            List<AdminPaymentRow> payments,
            BillMember member,
            ManualDiscount manualDiscount,
            DiscountCap employeeDiscountCap) {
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
                payments,
                b.discounts(),
                member,
                manualDiscount,
                null,
                employeeDiscountCap);
    }

    @Override
    public String toString() {
        return "AdminBill[id=" + id + "]";
    }
}
