package com.vendora.ordering.model;

// What the payment module may know about a bill. billType: QUEUE or TABLE; tableId is null for QUEUE.
public record PayableBill(
        long id, boolean open, BillPaymentStatus paymentStatus, long totalSatang, String billType, Long tableId) {

    public boolean isTable() {
        return tableId != null;
    }
}
