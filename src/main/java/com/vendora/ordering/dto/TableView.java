package com.vendora.ordering.dto;

import java.time.Instant;

// waitingForStaff: the shop opens tables itself and this one has no bill yet. orderCount skips cancelled orders.
public record TableView(String tableName, boolean orderingEnabled, boolean waitingForStaff, OpenBill openBill) {

    public record OpenBill(
            String publicToken, long totalSatang, int orderCount, Instant billRequestedAt, String paymentStatus) {}
}
