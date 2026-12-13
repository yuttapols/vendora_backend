package com.vendora.report.dto;

import java.time.LocalDate;
import java.util.List;

// Design ITER4 §5.3 R1. sales is null for an employee of a shop that does not share sales; openOrders is null for
// a table shop, openTables and billRequested are null for a queue shop.
public record DashboardDto(
        LocalDate businessDate,
        String timezone,
        Sales sales,
        long pendingPayments,
        long lowStock,
        OpenOrders openOrders,
        Long openTables,
        Long billRequested) {

    public record Sales(long netSatang, long billCount, long avgBillSatang, List<MethodTotal> byMethod) {}

    public record OpenOrders(long placed, long preparing, long ready) {}
}
