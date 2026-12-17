package com.vendora.ordering.model;

// What the payment module may know about a bill. billType: QUEUE or TABLE; tableId is null for QUEUE. customerId:
// the member who earns the points of the bill, or null (design ITER6 §1).
public record PayableBill(
        long id,
        boolean open,
        BillPaymentStatus paymentStatus,
        long subtotalSatang,
        long totalSatang,
        String billType,
        Long tableId,
        Long customerId,
        int pointsRedeemed) {

    public boolean isTable() {
        return tableId != null;
    }
}
