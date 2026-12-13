package com.vendora.report.dto;

import com.vendora.report.model.Granularity;
import java.time.LocalDate;
import java.util.List;

// Design ITER4 §5.5 R5. series sums every product of rows per bucket.
public record StockReport(
        Granularity granularity, LocalDate from, LocalDate to, String timezone, List<Point> series, List<Row> rows) {

    public record Point(String period, long inQty, long outQty) {}

    public record Row(
            long productId,
            String name,
            String sku,
            boolean tracked,
            boolean deleted,
            long opening,
            long inQty,
            long outQty,
            long closing,
            long currentQty,
            long lowStockThreshold,
            boolean low) {}
}
