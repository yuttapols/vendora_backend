package com.vendora.report.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Writes daily_sales and daily_product_sales in the transaction that confirms or voids a payment (design ITER4
// §3.5, BR-RP1-2). The caller holds the lock on the bill; the advisory lock of the shop comes after it, then the
// daily rows. A paid bill cannot change its orders or its discounts (a void does not touch them, design ITER6 §4.2),
// so a void computes exactly what the confirm added. The discount is booked in its three parts (design ITER6
// §10.4); a payment NONE counts the bill in none_count with no money (§4.4).
@Service
public class SalesLedger {

    private static final Logger log = LoggerFactory.getLogger(SalesLedger.class);

    // Totals of one bill: orders that are not cancelled, money from the bill row.
    private static final String BILL_TOTALS = """
            SELECT b.subtotal_satang AS gross, b.discount_satang AS discount,
                   b.promo_discount_satang AS promo, b.manual_discount_satang AS manual,
                   b.points_discount_satang AS points,
                   (SELECT count(*) FROM orders o
                     WHERE o.company_id = b.company_id AND o.bill_id = b.id AND o.status <> 'CANCELLED') AS order_count,
                   (SELECT COALESCE(SUM(i.quantity), 0) FROM order_items i
                      JOIN orders o ON o.company_id = i.company_id AND o.id = i.order_id
                     WHERE i.company_id = b.company_id AND o.bill_id = b.id AND o.status <> 'CANCELLED') AS items_sold
              FROM bills b
             WHERE b.company_id = :cid AND b.id = :billId
            """;

    // One row per product of the bill, in product order so concurrent writers take row locks in the same order.
    private static final String PRODUCT_TOTALS = """
            SELECT i.product_id,
                   (array_agg(i.product_name ORDER BY i.id DESC))[1] AS product_name,
                   SUM(i.quantity) AS quantity,
                   SUM(i.line_total_satang) AS net
              FROM order_items i
              JOIN orders o ON o.company_id = i.company_id AND o.id = i.order_id
             WHERE i.company_id = :cid AND o.bill_id = :billId AND o.status <> 'CANCELLED'
             GROUP BY i.product_id
             ORDER BY i.product_id
            """;

    private final JdbcClient jdbc;

    public SalesLedger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // sign = +1 when a payment becomes PAID, -1 when it is voided. businessDate is payments.business_date, so a
    // void takes the sale back from the day it was confirmed. method: CASH, PROMPTPAY, BANK_TRANSFER or NONE.
    @Transactional(propagation = Propagation.MANDATORY)
    public void apply(long companyId, long billId, LocalDate businessDate, String method, long amountSatang, int sign) {
        if (sign != 1 && sign != -1) {
            throw new IllegalArgumentException("sign must be +1 or -1");
        }
        String column = methodColumn(method);
        if (column.equals("none") && amountSatang != 0) {
            throw new IllegalArgumentException("A payment NONE has no amount");
        }
        lockShop(companyId);
        if (sign > 0) {
            add(companyId, billId, businessDate, column, amountSatang);
        } else {
            takeBack(companyId, billId, businessDate, column, amountSatang);
        }
    }

    // Also taken by the rebuild of I4-B, so a rebuild and a confirm of the same shop take turns.
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockShop(long companyId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('vendora.sales:' || :cid, 0))")
                .param("cid", companyId)
                .query((rs, n) -> 1)
                .list();
    }

    private void add(long cid, long billId, LocalDate day, String column, long amount) {
        // Every value inserted is >= 0: the CHECK of V16 applies to the proposed row before ON CONFLICT.
        int rows = jdbc.sql("WITH s AS (" + BILL_TOTALS + ")\n" + """
                        INSERT INTO daily_sales (company_id, business_date, bill_count, order_count, items_sold,
                                                 gross_satang, discount_satang, promo_discount_satang,
                                                 manual_discount_satang, points_discount_satang, net_satang,
                                                 cash_satang, promptpay_satang, transfer_satang,
                                                 cash_count, promptpay_count, transfer_count, none_count, updated_at)
                        SELECT :cid, :day, 1, s.order_count, s.items_sold, s.gross, s.discount, s.promo, s.manual,
                               s.points, :net, :cash, :promptpay, :transfer, :cashCount, :promptpayCount,
                               :transferCount, :noneCount, now()
                          FROM s
                        ON CONFLICT (company_id, business_date) DO UPDATE SET
                            bill_count = daily_sales.bill_count + EXCLUDED.bill_count,
                            order_count = daily_sales.order_count + EXCLUDED.order_count,
                            items_sold = daily_sales.items_sold + EXCLUDED.items_sold,
                            gross_satang = daily_sales.gross_satang + EXCLUDED.gross_satang,
                            discount_satang = daily_sales.discount_satang + EXCLUDED.discount_satang,
                            promo_discount_satang = daily_sales.promo_discount_satang + EXCLUDED.promo_discount_satang,
                            manual_discount_satang =
                                daily_sales.manual_discount_satang + EXCLUDED.manual_discount_satang,
                            points_discount_satang =
                                daily_sales.points_discount_satang + EXCLUDED.points_discount_satang,
                            net_satang = daily_sales.net_satang + EXCLUDED.net_satang,
                            cash_satang = daily_sales.cash_satang + EXCLUDED.cash_satang,
                            promptpay_satang = daily_sales.promptpay_satang + EXCLUDED.promptpay_satang,
                            transfer_satang = daily_sales.transfer_satang + EXCLUDED.transfer_satang,
                            cash_count = daily_sales.cash_count + EXCLUDED.cash_count,
                            promptpay_count = daily_sales.promptpay_count + EXCLUDED.promptpay_count,
                            transfer_count = daily_sales.transfer_count + EXCLUDED.transfer_count,
                            none_count = daily_sales.none_count + EXCLUDED.none_count,
                            updated_at = now()
                        """)
                .param("cid", cid)
                .param("billId", billId)
                .param("day", day)
                .param("net", amount)
                .param("cash", column.equals("cash") ? amount : 0L)
                .param("promptpay", column.equals("promptpay") ? amount : 0L)
                .param("transfer", column.equals("transfer") ? amount : 0L)
                .param("cashCount", column.equals("cash") ? 1 : 0)
                .param("promptpayCount", column.equals("promptpay") ? 1 : 0)
                .param("transferCount", column.equals("transfer") ? 1 : 0)
                .param("noneCount", column.equals("none") ? 1 : 0)
                .update();
        if (rows != 1) {
            throw broken(cid, billId, day, "bill not found");
        }
        jdbc.sql("""
                        INSERT INTO daily_product_sales (company_id, business_date, product_id, product_name,
                                                         quantity, net_satang)
                        SELECT :cid, :day, t.product_id, t.product_name, t.quantity, t.net
                          FROM (""" + PRODUCT_TOTALS + """
                        ) t
                        ON CONFLICT (company_id, business_date, product_id) DO UPDATE SET
                            product_name = EXCLUDED.product_name,
                            quantity = daily_product_sales.quantity + EXCLUDED.quantity,
                            net_satang = daily_product_sales.net_satang + EXCLUDED.net_satang
                        """)
                .param("cid", cid)
                .param("billId", billId)
                .param("day", day)
                .update();
    }

    // A plain UPDATE: a void of a day that has no row, or a total that would go below 0, means the ledger is out of
    // step with the payments. The transaction fails (ER-000-006) until a SUPER_ADMIN rebuilds the shop.
    private void takeBack(long cid, long billId, LocalDate day, String column, long amount) {
        int rows = jdbc.sql("WITH s AS (" + BILL_TOTALS + ")\n" + """
                        UPDATE daily_sales d SET
                            bill_count = d.bill_count - 1,
                            order_count = d.order_count - s.order_count,
                            items_sold = d.items_sold - s.items_sold,
                            gross_satang = d.gross_satang - s.gross,
                            discount_satang = d.discount_satang - s.discount,
                            promo_discount_satang = d.promo_discount_satang - s.promo,
                            manual_discount_satang = d.manual_discount_satang - s.manual,
                            points_discount_satang = d.points_discount_satang - s.points,
                            net_satang = d.net_satang - :net,
                            cash_satang = d.cash_satang - :cash,
                            promptpay_satang = d.promptpay_satang - :promptpay,
                            transfer_satang = d.transfer_satang - :transfer,
                            cash_count = d.cash_count - :cashCount,
                            promptpay_count = d.promptpay_count - :promptpayCount,
                            transfer_count = d.transfer_count - :transferCount,
                            none_count = d.none_count - :noneCount,
                            updated_at = now()
                          FROM s
                         WHERE d.company_id = :cid AND d.business_date = :day
                        """)
                .param("cid", cid)
                .param("billId", billId)
                .param("day", day)
                .param("net", amount)
                .param("cash", column.equals("cash") ? amount : 0L)
                .param("promptpay", column.equals("promptpay") ? amount : 0L)
                .param("transfer", column.equals("transfer") ? amount : 0L)
                .param("cashCount", column.equals("cash") ? 1 : 0)
                .param("promptpayCount", column.equals("promptpay") ? 1 : 0)
                .param("transferCount", column.equals("transfer") ? 1 : 0)
                .param("noneCount", column.equals("none") ? 1 : 0)
                .update();
        if (rows != 1) {
            throw broken(cid, billId, day, "no daily_sales row");
        }
        // Counts the product rows of the bill and the rows actually updated; a missing day row is a broken ledger.
        int[] counts = jdbc.sql("WITH t AS (" + PRODUCT_TOTALS + "),\n" + """
                        u AS (
                            UPDATE daily_product_sales d SET
                                quantity = d.quantity - t.quantity,
                                net_satang = d.net_satang - t.net
                              FROM t
                             WHERE d.company_id = :cid AND d.business_date = :day AND d.product_id = t.product_id
                            RETURNING 1)
                        SELECT (SELECT count(*) FROM t) AS expected, (SELECT count(*) FROM u) AS updated
                        """)
                .param("cid", cid)
                .param("billId", billId)
                .param("day", day)
                .query((rs, n) -> new int[] {rs.getInt("expected"), rs.getInt("updated")})
                .single();
        if (counts[0] != counts[1]) {
            throw broken(cid, billId, day, "missing daily_product_sales rows");
        }
    }

    private static String methodColumn(String method) {
        return switch (method) {
            case "CASH" -> "cash";
            case "PROMPTPAY" -> "promptpay";
            case "BANK_TRANSFER" -> "transfer";
            case "NONE" -> "none";
            default -> throw new IllegalArgumentException("Unknown payment method " + method);
        };
    }

    private static BusinessException broken(long cid, long billId, LocalDate day, String what) {
        log.error("Sales ledger out of step for company {} bill {} day {}: {}; rebuild needed", cid, billId, day, what);
        return new BusinessException(ErrorCode.DATA_CONFLICT);
    }
}
