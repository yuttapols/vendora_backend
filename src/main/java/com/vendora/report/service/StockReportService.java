package com.vendora.report.service;

import com.vendora.report.dto.StockReport;
import com.vendora.report.model.Granularity;
import com.vendora.report.model.ReportRange;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Stock report (design ITER4 §5.5, BR-RP4). products.stock_qty changes only through stock_movements, so opening
// is the qty_after of the last movement before the range and closing = opening + in - out. Buckets follow the
// shop's timezone. Access (ADMIN_COMPANY only) is enforced on the controller.
@Service
@Transactional(readOnly = true)
public class StockReportService {

    // Products in the report: tracked and not deleted, plus any product that moved in the range (deleted or no
    // longer tracked, shown with its flags). lowOnly keeps the products that are low right now.
    private static final String PRODUCTS = """
            p AS (
                SELECT pr.id, pr.name, pr.sku, pr.track_stock, pr.deleted_at IS NOT NULL AS deleted,
                       pr.stock_qty, pr.low_stock_threshold
                  FROM products pr
                 WHERE pr.company_id = :cid
                   AND ((pr.track_stock AND pr.deleted_at IS NULL)
                        OR EXISTS (SELECT 1 FROM stock_movements m
                                    WHERE m.company_id = :cid AND m.product_id = pr.id
                                      AND m.created_at >= :fromTs AND m.created_at < :toTs))
                   AND (NOT CAST(:lowOnly AS boolean)
                        OR (pr.track_stock AND pr.deleted_at IS NULL AND pr.stock_qty <= pr.low_stock_threshold))
            )""";

    private static final String MOVES = PRODUCTS + """
            ,
            o AS (
                SELECT p.id, COALESCE(l.qty_after, 0) AS opening
                  FROM p
                  LEFT JOIN LATERAL (
                        SELECT m.qty_after FROM stock_movements m
                         WHERE m.company_id = :cid AND m.product_id = p.id AND m.created_at < :fromTs
                         ORDER BY m.created_at DESC, m.id DESC
                         LIMIT 1) l ON TRUE
            ),
            mv AS (
                SELECT m.product_id,
                       CAST(date_trunc(CAST(:field AS text), m.created_at AT TIME ZONE CAST(:tz AS text)) AS date)
                           AS bucket,
                       COALESCE(SUM(m.qty_change) FILTER (WHERE m.qty_change > 0), 0) AS in_qty,
                       COALESCE(-SUM(m.qty_change) FILTER (WHERE m.qty_change < 0), 0) AS out_qty
                  FROM stock_movements m
                 WHERE m.company_id = :cid AND m.created_at >= :fromTs AND m.created_at < :toTs
                   AND m.product_id IN (SELECT id FROM p)
                 GROUP BY 1, 2
            )""";

    private static final String ROWS = "WITH " + MOVES + """

            SELECT p.id, p.name, p.sku, p.track_stock, p.deleted, p.stock_qty, p.low_stock_threshold, o.opening,
                   COALESCE(SUM(mv.in_qty), 0) AS in_qty, COALESCE(SUM(mv.out_qty), 0) AS out_qty
              FROM p
              JOIN o ON o.id = p.id
              LEFT JOIN mv ON mv.product_id = p.id
             GROUP BY p.id, p.name, p.sku, p.track_stock, p.deleted, p.stock_qty, p.low_stock_threshold, o.opening
             ORDER BY p.name, p.id
            """;

    private static final String SERIES = "WITH " + MOVES + """

            SELECT bucket, SUM(in_qty) AS in_qty, SUM(out_qty) AS out_qty
              FROM mv
             GROUP BY bucket
            """;

    private static final String PRODUCT_COUNT = "WITH " + PRODUCTS + "\nSELECT count(*) FROM p";

    // One row per (bucket, product); a bucket's opening is the range opening plus the net change of earlier buckets.
    private static final String CSV_ROWS = "WITH " + MOVES + """
            ,
            b AS (
                SELECT CAST(g AS date) AS bucket
                  FROM generate_series(CAST(:fromDate AS timestamp), CAST(:lastBucket AS timestamp),
                                       CAST(:step AS interval)) AS g
            )
            SELECT b.bucket, p.id, p.name, p.sku, p.track_stock, p.deleted, p.stock_qty, p.low_stock_threshold,
                   COALESCE(mv.in_qty, 0) AS in_qty, COALESCE(mv.out_qty, 0) AS out_qty,
                   o.opening + COALESCE(SUM(COALESCE(mv.in_qty, 0) - COALESCE(mv.out_qty, 0))
                       OVER (PARTITION BY p.id ORDER BY b.bucket ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING), 0)
                       AS opening
              FROM b
             CROSS JOIN p
              JOIN o ON o.id = p.id
              LEFT JOIN mv ON mv.product_id = p.id AND mv.bucket = b.bucket
             ORDER BY b.bucket, p.name, p.id
            """;

    // A CSV line: one product in one bucket.
    public record CsvLine(LocalDate bucket, StockReport.Row row) {}

    private final JdbcClient jdbc;
    private final ReportRanges ranges;

    public StockReportService(JdbcClient jdbc, ReportRanges ranges) {
        this.jdbc = jdbc;
        this.ranges = ranges;
    }

    public ReportRange range(long companyId, Granularity granularity, LocalDate from, LocalDate to) {
        return ranges.buckets(companyId, granularity, from, to);
    }

    public StockReport report(long companyId, Granularity granularity, LocalDate from, LocalDate to, boolean lowOnly) {
        ReportRange range = range(companyId, granularity, from, to);
        List<StockReport.Row> rows = bind(jdbc.sql(ROWS), companyId, range, lowOnly)
                .query((rs, n) -> row(rs, rs.getLong("opening"), rs.getLong("in_qty"), rs.getLong("out_qty")))
                .list();
        Map<LocalDate, long[]> moved = new HashMap<>();
        bind(jdbc.sql(SERIES), companyId, range, lowOnly)
                .query((rs, n) -> moved.put(
                        rs.getObject("bucket", LocalDate.class),
                        new long[] {rs.getLong("in_qty"), rs.getLong("out_qty")}))
                .list();
        List<StockReport.Point> series = range.buckets().stream()
                .map(day -> {
                    long[] m = moved.getOrDefault(day, new long[2]);
                    return new StockReport.Point(range.label(day), m[0], m[1]);
                })
                .toList();
        return new StockReport(
                granularity, range.from(), range.to(), range.zone().getId(), series, rows);
    }

    // Rows of the CSV = buckets x products, counted before anything is written (design §6).
    public long csvRowCount(long companyId, ReportRange range, boolean lowOnly) {
        long products = jdbc.sql(PRODUCT_COUNT)
                .param("cid", companyId)
                .param("fromTs", range.fromTs().atOffset(ZoneOffset.UTC))
                .param("toTs", range.toTs().atOffset(ZoneOffset.UTC))
                .param("lowOnly", lowOnly)
                .query(Long.class)
                .single();
        return products * range.buckets().size();
    }

    // Streams with a server-side cursor; must run inside a transaction.
    public void eachCsvLine(long companyId, ReportRange range, boolean lowOnly, Consumer<CsvLine> sink) {
        try (Stream<CsvLine> lines = bind(jdbc.sql(CSV_ROWS), companyId, range, lowOnly)
                .param("fromDate", range.from())
                .param("lastBucket", range.lastBucket())
                .param("step", range.granularity().sqlStep())
                .withFetchSize(ReportExports.FETCH_SIZE)
                .query((rs, n) -> {
                    long opening = rs.getLong("opening");
                    long in = rs.getLong("in_qty");
                    long out = rs.getLong("out_qty");
                    return new CsvLine(rs.getObject("bucket", LocalDate.class), row(rs, opening, in, out));
                })
                .stream()) {
            lines.forEach(sink);
        }
    }

    private static StatementSpec bind(StatementSpec spec, long companyId, ReportRange range, boolean lowOnly) {
        return spec.param("cid", companyId)
                .param("fromTs", range.fromTs().atOffset(ZoneOffset.UTC))
                .param("toTs", range.toTs().atOffset(ZoneOffset.UTC))
                .param("lowOnly", lowOnly)
                .param("field", range.granularity().sqlField())
                .param("tz", range.zone().getId());
    }

    private static StockReport.Row row(ResultSet rs, long opening, long in, long out) throws SQLException {
        boolean tracked = rs.getBoolean("track_stock");
        boolean deleted = rs.getBoolean("deleted");
        long current = rs.getLong("stock_qty");
        long threshold = rs.getLong("low_stock_threshold");
        return new StockReport.Row(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("sku"),
                tracked,
                deleted,
                opening,
                in,
                out,
                opening + in - out,
                current,
                threshold,
                tracked && !deleted && current <= threshold);
    }
}
