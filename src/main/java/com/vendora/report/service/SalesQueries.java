package com.vendora.report.service;

import com.vendora.report.dto.MethodTotal;
import com.vendora.report.dto.TopProduct;
import com.vendora.report.model.ReportRange;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

// Read-only SQL on daily_sales and daily_product_sales (design ITER4 §5.1, §5.4). Every statement is bound to
// company_id; the bucket size is a bound parameter of date_trunc, never part of the SQL text.
@Component
public class SalesQueries {

    // Totals of one bucket, or of a whole range.
    public record Totals(
            long bills,
            long orders,
            long items,
            long gross,
            long discount,
            long net,
            long cash,
            long promptpay,
            long transfer,
            long cashCount,
            long promptpayCount,
            long transferCount,
            long noneCount,
            long promoDiscount,
            long manualDiscount,
            long pointsDiscount) {

        static final Totals ZERO = new Totals(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

        Totals plus(Totals o) {
            return new Totals(
                    bills + o.bills,
                    orders + o.orders,
                    items + o.items,
                    gross + o.gross,
                    discount + o.discount,
                    net + o.net,
                    cash + o.cash,
                    promptpay + o.promptpay,
                    transfer + o.transfer,
                    cashCount + o.cashCount,
                    promptpayCount + o.promptpayCount,
                    transferCount + o.transferCount,
                    noneCount + o.noneCount,
                    promoDiscount + o.promoDiscount,
                    manualDiscount + o.manualDiscount,
                    pointsDiscount + o.pointsDiscount);
        }

        public long avgBill() {
            return bills == 0 ? 0 : net / bills;
        }

        public List<MethodTotal> byMethod() {
            return List.of(
                    new MethodTotal("CASH", cash, cashCount),
                    new MethodTotal("PROMPTPAY", promptpay, promptpayCount),
                    new MethodTotal("BANK_TRANSFER", transfer, transferCount),
                    // Design ITER6 §4.4: bills closed with a total of 0.
                    new MethodTotal("NONE", 0, noneCount));
        }
    }

    public record Bucket(LocalDate start, Totals totals) {}

    // A product of the range, with its SKU for the CSV (null once the product row is gone or has none).
    public record ProductLine(long productId, String name, String sku, long quantity, long net) {}

    private static final String SUMS = """
            COALESCE(SUM(bill_count), 0) AS bills, COALESCE(SUM(order_count), 0) AS orders,
            COALESCE(SUM(items_sold), 0) AS items, COALESCE(SUM(gross_satang), 0) AS gross,
            COALESCE(SUM(discount_satang), 0) AS discount, COALESCE(SUM(net_satang), 0) AS net,
            COALESCE(SUM(cash_satang), 0) AS cash, COALESCE(SUM(promptpay_satang), 0) AS promptpay,
            COALESCE(SUM(transfer_satang), 0) AS transfer, COALESCE(SUM(cash_count), 0) AS cash_count,
            COALESCE(SUM(promptpay_count), 0) AS promptpay_count, COALESCE(SUM(transfer_count), 0) AS transfer_count,
            COALESCE(SUM(none_count), 0) AS none_count, COALESCE(SUM(promo_discount_satang), 0) AS promo_discount,
            COALESCE(SUM(manual_discount_satang), 0) AS manual_discount,
            COALESCE(SUM(points_discount_satang), 0) AS points_discount
            """;

    private static final String BUCKETS =
            "SELECT CAST(date_trunc(CAST(:field AS text), CAST(business_date AS timestamp))"
                    + " AS date) AS bucket, " + SUMS + """
              FROM daily_sales
             WHERE company_id = :cid AND business_date BETWEEN :from AND :to
             GROUP BY 1
             ORDER BY 1
            """;

    private static final String DAY = "SELECT " + SUMS + """
              FROM daily_sales
             WHERE company_id = :cid AND business_date = :day
            """;

    // Products sold in the range; a product whose sales were all voided (quantity 0) is left out.
    private static final String PRODUCTS = """
            SELECT product_id, (array_agg(product_name ORDER BY business_date DESC))[1] AS name,
                   SUM(quantity) AS quantity, SUM(net_satang) AS net
              FROM daily_product_sales
             WHERE company_id = :cid AND business_date BETWEEN :from AND :to
             GROUP BY product_id
            HAVING SUM(quantity) > 0
            """;

    private static final String TOP = PRODUCTS + """
             ORDER BY CASE WHEN CAST(:byQuantity AS boolean) THEN SUM(quantity) ELSE SUM(net_satang) END DESC,
                      product_id
             LIMIT :limit
            """;

    private static final String PRODUCT_LINES =
            "SELECT t.product_id, t.name, pr.sku, t.quantity, t.net FROM (" + PRODUCTS + """
            ) t
              LEFT JOIN products pr ON pr.company_id = :cid AND pr.id = t.product_id
             ORDER BY t.net DESC, t.product_id
            """;

    private static final String PRODUCT_COUNT = "SELECT count(*) FROM (" + PRODUCTS + ") t";

    private final JdbcClient jdbc;

    public SalesQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // One entry per bucket of the range, oldest first; a bucket without sales is all zero.
    public List<Bucket> buckets(long companyId, ReportRange range) {
        Map<LocalDate, Totals> found = new HashMap<>();
        jdbc.sql(BUCKETS)
                .param("field", range.granularity().sqlField())
                .param("cid", companyId)
                .param("from", range.from())
                .param("to", range.to())
                .query((rs, n) -> found.put(rs.getObject("bucket", LocalDate.class), totals(rs)))
                .list();
        return range.buckets().stream()
                .map(day -> new Bucket(day, found.getOrDefault(day, Totals.ZERO)))
                .toList();
    }

    public static Totals sum(List<Bucket> buckets) {
        Totals total = Totals.ZERO;
        for (Bucket b : buckets) {
            total = total.plus(b.totals());
        }
        return total;
    }

    public Totals day(long companyId, LocalDate day) {
        return jdbc.sql(DAY)
                .param("cid", companyId)
                .param("day", day)
                .query((rs, n) -> totals(rs))
                .single();
    }

    public List<TopProduct> top(long companyId, LocalDate from, LocalDate to, boolean byQuantity, int limit) {
        return jdbc.sql(TOP)
                .param("cid", companyId)
                .param("from", from)
                .param("to", to)
                .param("byQuantity", byQuantity)
                .param("limit", limit)
                .query((rs, n) -> new TopProduct(
                        rs.getLong("product_id"), rs.getString("name"), rs.getLong("quantity"), rs.getLong("net")))
                .list();
    }

    public long productCount(long companyId, LocalDate from, LocalDate to) {
        return jdbc.sql(PRODUCT_COUNT)
                .param("cid", companyId)
                .param("from", from)
                .param("to", to)
                .query(Long.class)
                .single();
    }

    // Streams with a server-side cursor; must run inside a transaction.
    public void eachProductLine(long companyId, LocalDate from, LocalDate to, Consumer<ProductLine> sink) {
        try (Stream<ProductLine> lines = jdbc
                .sql(PRODUCT_LINES)
                .param("cid", companyId)
                .param("from", from)
                .param("to", to)
                .withFetchSize(ReportExports.FETCH_SIZE)
                .query((rs, n) -> new ProductLine(
                        rs.getLong("product_id"),
                        rs.getString("name"),
                        rs.getString("sku"),
                        rs.getLong("quantity"),
                        rs.getLong("net")))
                .stream()) {
            lines.forEach(sink);
        }
    }

    private static Totals totals(ResultSet rs) throws SQLException {
        return new Totals(
                rs.getLong("bills"),
                rs.getLong("orders"),
                rs.getLong("items"),
                rs.getLong("gross"),
                rs.getLong("discount"),
                rs.getLong("net"),
                rs.getLong("cash"),
                rs.getLong("promptpay"),
                rs.getLong("transfer"),
                rs.getLong("cash_count"),
                rs.getLong("promptpay_count"),
                rs.getLong("transfer_count"),
                rs.getLong("none_count"),
                rs.getLong("promo_discount"),
                rs.getLong("manual_discount"),
                rs.getLong("points_discount"));
    }
}
