package com.vendora.ordering.dto;

import java.time.Instant;

// Never the qrToken: employees read this list, and the token is the key to the table.
public record TableDto(
        long id, String name, Integer seats, boolean orderingEnabled, int sortOrder, OpenBillDto openBill) {

    // orderCount leaves out cancelled orders, as totalSatang does.
    public record OpenBillDto(
            long id,
            long totalSatang,
            long orderCount,
            Instant openedAt,
            Instant billRequestedAt,
            String paymentStatus) {}
}
