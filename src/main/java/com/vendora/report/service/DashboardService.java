package com.vendora.report.service;

import com.vendora.common.security.CurrentPrincipal;
import com.vendora.report.dto.DashboardDto;
import com.vendora.report.service.SalesQueries.Totals;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Back office home (design ITER4 §5.3 R1): a few short queries, each on an index. "Today" is the shop's day.
@Service
@Transactional(readOnly = true)
public class DashboardService {

    private final JdbcClient jdbc;
    private final SalesQueries sales;
    private final ReportRanges ranges;
    private final ReportAccess access;
    private final Clock clock;

    public DashboardService(
            JdbcClient jdbc, SalesQueries sales, ReportRanges ranges, ReportAccess access, Clock clock) {
        this.jdbc = jdbc;
        this.sales = sales;
        this.ranges = ranges;
        this.access = access;
        this.clock = clock;
    }

    public DashboardDto dashboard(long companyId, CurrentPrincipal principal) {
        ZoneId zone = ranges.zone(companyId);
        LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
        DashboardDto.Sales todaySales = null;
        if (access.canViewSales(companyId, principal)) {
            Totals t = sales.day(companyId, today);
            todaySales = new DashboardDto.Sales(t.net(), t.bills(), t.avgBill(), t.byMethod());
        }
        boolean queueShop = "RETAIL_QUEUE"
                .equals(jdbc.sql("SELECT shop_type FROM companies WHERE id = :cid")
                        .param("cid", companyId)
                        .query(String.class)
                        .single());
        long pending = count("SELECT count(*) FROM payments WHERE company_id = :cid AND status = 'PENDING'", companyId);
        long lowStock = count("""
                        SELECT count(*) FROM products
                         WHERE company_id = :cid AND track_stock AND deleted_at IS NULL
                           AND stock_qty <= low_stock_threshold
                        """, companyId);
        DashboardDto.OpenOrders openOrders = null;
        Long openTables = null;
        Long billRequested = null;
        if (queueShop) {
            openOrders = jdbc.sql("""
                            SELECT count(*) FILTER (WHERE status = 'PLACED') AS placed,
                                   count(*) FILTER (WHERE status = 'PREPARING') AS preparing,
                                   count(*) FILTER (WHERE status = 'READY') AS ready
                              FROM orders
                             WHERE company_id = :cid AND status IN ('PLACED', 'PREPARING', 'READY')
                            """)
                    .param("cid", companyId)
                    .query((rs, n) -> new DashboardDto.OpenOrders(
                            rs.getLong("placed"), rs.getLong("preparing"), rs.getLong("ready")))
                    .single();
        } else {
            long[] tables = jdbc.sql("""
                            SELECT count(*) AS open_tables,
                                   count(*) FILTER (WHERE bill_requested_at IS NOT NULL
                                                      AND payment_status <> 'PAID') AS bill_requested
                              FROM bills
                             WHERE company_id = :cid AND status = 'OPEN' AND bill_type = 'TABLE'
                            """)
                    .param("cid", companyId)
                    .query((rs, n) -> new long[] {rs.getLong("open_tables"), rs.getLong("bill_requested")})
                    .single();
            openTables = tables[0];
            billRequested = tables[1];
        }
        return new DashboardDto(
                today, zone.getId(), todaySales, pending, lowStock, openOrders, openTables, billRequested);
    }

    private long count(String sql, long companyId) {
        return jdbc.sql(sql).param("cid", companyId).query(Long.class).single();
    }
}
