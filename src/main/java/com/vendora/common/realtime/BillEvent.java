package com.vendora.common.realtime;

// A signal only: clients load the new state themselves, so nothing about the order is inside (design ITER3 §7).
public record BillEvent(long companyId, long billId, Type type) {

    public enum Type {
        ORDER_PLACED("order.placed"),
        ORDER_STATUS_CHANGED("order.status_changed"),
        BILL_REQUESTED("bill.requested"),
        BILL_CLOSED("bill.closed"),
        PAYMENT_SUBMITTED("payment.submitted"),
        PAYMENT_REJECTED("payment.rejected"),
        PAYMENT_CONFIRMED("payment.confirmed"),
        PAYMENT_VOIDED("payment.voided");

        private final String wireName;

        Type(String wireName) {
            this.wireName = wireName;
        }

        public String wireName() {
            return wireName;
        }
    }
}
