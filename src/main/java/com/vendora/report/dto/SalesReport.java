package com.vendora.report.dto;

import com.vendora.report.model.Granularity;
import java.time.LocalDate;
import java.util.List;

// Design ITER4 §5.3 R2. from/to are the range widened to whole buckets.
public record SalesReport(
        Granularity granularity,
        LocalDate from,
        LocalDate to,
        String timezone,
        Summary summary,
        List<Point> series,
        List<MethodTotal> byMethod,
        List<TopProduct> topProducts) {

    public record Summary(
            long netSatang,
            long grossSatang,
            long discountSatang,
            long billCount,
            long orderCount,
            long itemsSold,
            long avgBillSatang,
            // Design ITER6 §10.4: discountSatang split by kind; the three add up to it.
            long promoDiscountSatang,
            long manualDiscountSatang,
            long pointsDiscountSatang) {}

    public record Point(String period, long netSatang, long billCount, long orderCount, long itemsSold) {}
}
