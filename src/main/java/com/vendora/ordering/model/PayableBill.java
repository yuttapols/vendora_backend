package com.vendora.ordering.model;

// What the payment module may know about a bill.
public record PayableBill(long id, boolean open, BillPaymentStatus paymentStatus, long totalSatang) {}
