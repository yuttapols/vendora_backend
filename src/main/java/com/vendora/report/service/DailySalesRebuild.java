package com.vendora.report.service;

import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.report.dto.RebuildResult;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Recomputes daily_sales and daily_product_sales of one shop from its PAID payments (design ITER4 §5.3 R7, BR-RP6).
// Takes the same advisory lock as SalesLedger, so a confirm or void of that shop waits until the rebuild commits.
// The numbers follow SalesLedger exactly: orders that are not cancelled, gross/discount from the bill, net from
// the payment, product lines before bill discounts, the discount in its three parts and NONE in none_count (design
// ITER6 §10.4).
@Service
public class DailySalesRebuild {

    private static final String SALES = """
            WITH pb AS (
                SELECT p.business_date, p.method, p.amount_satang, b.subtotal_satang AS gross,
                       b.discount_satang AS discount, b.promo_discount_satang AS promo,
                       b.manual_discount_satang AS manual, b.points_discount_satang AS points,
                       (SELECT count(*) FROM orders o
                         WHERE o.company_id = p.company_id AND o.bill_id = p.bill_id AND o.status <> 'CANCELLED')
                           AS order_count,
                       (SELECT COALESCE(SUM(i.quantity), 0) FROM order_items i
                          JOIN orders o ON o.company_id = i.company_id AND o.id = i.order_id
                         WHERE i.company_id = p.company_id AND o.bill_id = p.bill_id AND o.status <> 'CANCELLED')
                           AS items_sold
                  FROM payments p
                  JOIN bills b ON b.company_id = p.company_id AND b.id = p.bill_id
                 WHERE p.company_id = :cid AND p.status = 'PAID' AND p.business_date BETWEEN :from AND :to
            )
            INSERT INTO daily_sales (company_id, business_date, bill_count, order_count, items_sold,
                                     gross_satang, discount_satang, promo_discount_satang, manual_discount_satang,
                                     points_discount_satang, net_satang,
                                     cash_satang, promptpay_satang, transfer_satang,
                                     cash_count, promptpay_count, transfer_count, none_count, updated_at)
            SELECT :cid, business_date, count(*), SUM(order_count), SUM(items_sold),
                   SUM(gross), SUM(discount), SUM(promo), SUM(manual), SUM(points), SUM(amount_satang),
                   COALESCE(SUM(amount_satang) FILTER (WHERE method = 'CASH'), 0),
                   COALESCE(SUM(amount_satang) FILTER (WHERE method = 'PROMPTPAY'), 0),
                   COALESCE(SUM(amount_satang) FILTER (WHERE method = 'BANK_TRANSFER'), 0),
                   count(*) FILTER (WHERE method = 'CASH'),
                   count(*) FILTER (WHERE method = 'PROMPTPAY'),
                   count(*) FILTER (WHERE method = 'BANK_TRANSFER'),
                   count(*) FILTER (WHERE method = 'NONE'),
                   now()
              FROM pb
             GROUP BY business_date
            """;

    private static final String PRODUCTS = """
            INSERT INTO daily_product_sales (company_id, business_date, product_id, product_name, quantity, net_satang)
            SELECT :cid, p.business_date, i.product_id, (array_agg(i.product_name ORDER BY i.id DESC))[1],
                   SUM(i.quantity), SUM(i.line_total_satang)
              FROM payments p
              JOIN orders o ON o.company_id = p.company_id AND o.bill_id = p.bill_id AND o.status <> 'CANCELLED'
              JOIN order_items i ON i.company_id = o.company_id AND i.order_id = o.id
             WHERE p.company_id = :cid AND p.status = 'PAID' AND p.business_date BETWEEN :from AND :to
             GROUP BY p.business_date, i.product_id
            """;

    private final JdbcClient jdbc;
    private final SalesLedger ledger;
    private final AuditLogService audit;

    public DailySalesRebuild(JdbcClient jdbc, SalesLedger ledger, AuditLogService audit) {
        this.jdbc = jdbc;
        this.ledger = ledger;
        this.audit = audit;
    }

    // companyId comes from the console path: only SUPER_ADMIN reaches this (controller).
    @Transactional
    public RebuildResult rebuild(long companyId, LocalDate from, LocalDate to) {
        ReportRanges.requireDays(from, to);
        boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM companies WHERE id = :cid)")
                .param("cid", companyId)
                .query(Boolean.class)
                .single();
        if (!exists) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        ledger.lockShop(companyId);
        jdbc.sql("DELETE FROM daily_product_sales WHERE company_id = :cid AND business_date BETWEEN :from AND :to")
                .param("cid", companyId)
                .param("from", from)
                .param("to", to)
                .update();
        jdbc.sql("DELETE FROM daily_sales WHERE company_id = :cid AND business_date BETWEEN :from AND :to")
                .param("cid", companyId)
                .param("from", from)
                .param("to", to)
                .update();
        jdbc.sql(SALES)
                .param("cid", companyId)
                .param("from", from)
                .param("to", to)
                .update();
        jdbc.sql(PRODUCTS)
                .param("cid", companyId)
                .param("from", from)
                .param("to", to)
                .update();
        RebuildResult result = jdbc.sql("""
                        SELECT count(*) AS days, COALESCE(SUM(bill_count), 0) AS bills,
                               COALESCE(SUM(net_satang), 0) AS net
                          FROM daily_sales
                         WHERE company_id = :cid AND business_date BETWEEN :from AND :to
                        """)
                .param("cid", companyId)
                .param("from", from)
                .param("to", to)
                .query((rs, n) -> new RebuildResult(rs.getLong("days"), rs.getLong("bills"), rs.getLong("net")))
                .single();
        audit.record(
                AuditAction.DAILY_SALES_REBUILT,
                companyId,
                "COMPANY",
                companyId,
                Map.of(
                        "from",
                        from.toString(),
                        "to",
                        to.toString(),
                        "days",
                        result.days(),
                        "bills",
                        result.bills(),
                        "netSatang",
                        result.netSatang()));
        return result;
    }
}
