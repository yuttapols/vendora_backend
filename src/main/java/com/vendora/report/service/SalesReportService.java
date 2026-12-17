package com.vendora.report.service;

import com.vendora.common.security.CurrentPrincipal;
import com.vendora.report.dto.SalesReport;
import com.vendora.report.dto.TopProduct;
import com.vendora.report.model.Granularity;
import com.vendora.report.model.ReportRange;
import com.vendora.report.service.SalesQueries.Bucket;
import com.vendora.report.service.SalesQueries.Totals;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Sales report and top products (design ITER4 §5.1-5.3 R2, R4). Sales = payments PAID now, by the day they were
// confirmed, read from daily_sales which SalesLedger keeps in the payment's own transaction.
@Service
@Transactional(readOnly = true)
public class SalesReportService {

    static final int TOP_IN_REPORT = 10;

    private final SalesQueries queries;
    private final ReportRanges ranges;
    private final ReportAccess access;

    public SalesReportService(SalesQueries queries, ReportRanges ranges, ReportAccess access) {
        this.queries = queries;
        this.ranges = ranges;
        this.access = access;
    }

    public SalesReport report(
            long companyId, CurrentPrincipal principal, Granularity granularity, LocalDate from, LocalDate to) {
        access.requireSales(companyId, principal);
        ReportRange range = ranges.buckets(companyId, granularity, from, to);
        List<Bucket> buckets = queries.buckets(companyId, range);
        Totals total = SalesQueries.sum(buckets);
        List<SalesReport.Point> series = buckets.stream()
                .map(b -> new SalesReport.Point(
                        range.label(b.start()),
                        b.totals().net(),
                        b.totals().bills(),
                        b.totals().orders(),
                        b.totals().items()))
                .toList();
        SalesReport.Summary summary = new SalesReport.Summary(
                total.net(),
                total.gross(),
                total.discount(),
                total.bills(),
                total.orders(),
                total.items(),
                total.avgBill(),
                total.promoDiscount(),
                total.manualDiscount(),
                total.pointsDiscount());
        return new SalesReport(
                granularity,
                range.from(),
                range.to(),
                range.zone().getId(),
                summary,
                series,
                total.byMethod(),
                queries.top(companyId, range.from(), range.to(), false, TOP_IN_REPORT));
    }

    public List<TopProduct> topProducts(
            long companyId, CurrentPrincipal principal, LocalDate from, LocalDate to, boolean byQuantity, int limit) {
        access.requireSales(companyId, principal);
        ReportRanges.requireDays(from, to);
        return queries.top(companyId, from, to, byQuantity, limit);
    }
}
