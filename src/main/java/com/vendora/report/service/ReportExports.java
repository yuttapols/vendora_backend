package com.vendora.report.service;

import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.csv.CsvWriter;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.i18n.Messages;
import com.vendora.common.ratelimit.ShopPermits;
import com.vendora.report.dto.StockReport;
import com.vendora.report.model.Granularity;
import com.vendora.report.model.ReportRange;
import com.vendora.report.service.SalesQueries.Bucket;
import com.vendora.report.service.SalesQueries.Totals;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

// CSV exports (design ITER4 §6). Rows are counted before the first byte, because once the stream has started the
// response can no longer turn into an error; the rows themselves are read with a server-side cursor in a
// read-only transaction on the streaming thread. At most two exports run at once in the whole system, and one per
// shop, so a slow reader of one shop cannot hold both (security review I4-S L1).
@Service
public class ReportExports {

    public enum SalesKind {
        SERIES,
        PRODUCTS
    }

    static final int FETCH_SIZE = 1000;
    static final long MAX_ROWS = 100_000;
    private static final int MAX_AT_ONCE = 2;
    private static final int MAX_AT_ONCE_PER_SHOP = 1;
    private static final long RETRY_AFTER_SECONDS = 10;
    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private static final List<String> SERIES_HEADER = List.of(
            "period",
            "bills",
            "orders",
            "items",
            "gross",
            "discount",
            "promoDiscount",
            "manualDiscount",
            "pointsDiscount",
            "net",
            "cash",
            "promptpay",
            "transfer",
            "cashCount",
            "promptpayCount",
            "transferCount");
    private static final List<String> PRODUCTS_HEADER = List.of("product", "sku", "quantity", "net");
    private static final List<String> STOCK_HEADER =
            List.of("period", "product", "sku", "opening", "in", "out", "closing", "current", "low");

    private final Semaphore running = new Semaphore(MAX_AT_ONCE);
    private final ShopPermits runningOfShop = new ShopPermits(MAX_AT_ONCE_PER_SHOP);
    private final SalesQueries sales;
    private final StockReportService stock;
    private final ReportRanges ranges;
    private final AuditLogService audit;
    private final Messages messages;
    private final TransactionTemplate readOnly;

    public ReportExports(
            SalesQueries sales,
            StockReportService stock,
            ReportRanges ranges,
            AuditLogService audit,
            Messages messages,
            PlatformTransactionManager txManager) {
        this.sales = sales;
        this.stock = stock;
        this.ranges = ranges;
        this.audit = audit;
        this.messages = messages;
        this.readOnly = new TransactionTemplate(txManager);
        this.readOnly.setReadOnly(true);
    }

    // R3. Access (ADMIN_COMPANY) and the REPORT_EXPORT rate limit are on the controller.
    public ResponseEntity<StreamingResponseBody> sales(
            long companyId, Granularity granularity, LocalDate from, LocalDate to, SalesKind kind) {
        ReportRange range = ranges.buckets(companyId, granularity, from, to);
        if (kind == SalesKind.PRODUCTS) {
            return export(
                    companyId,
                    "sales-products",
                    range,
                    PRODUCTS_HEADER,
                    () -> readOnly.execute(s -> sales.productCount(companyId, range.from(), range.to())),
                    csv -> sales.eachProductLine(
                            companyId,
                            range.from(),
                            range.to(),
                            line -> csv.text(line.name())
                                    .text(line.sku())
                                    .number(line.quantity())
                                    .money(line.net())
                                    .endRow()));
        }
        // At most 92 buckets: read them now, in the request thread, and only write them on the stream.
        List<Bucket> buckets = readOnly.execute(s -> sales.buckets(companyId, range));
        return export(companyId, "sales", range, SERIES_HEADER, buckets::size, csv -> {
            for (Bucket b : buckets) {
                Totals t = b.totals();
                csv.plain(range.label(b.start()))
                        .number(t.bills())
                        .number(t.orders())
                        .number(t.items())
                        .money(t.gross())
                        .money(t.discount())
                        .money(t.promoDiscount())
                        .money(t.manualDiscount())
                        .money(t.pointsDiscount())
                        .money(t.net())
                        .money(t.cash())
                        .money(t.promptpay())
                        .money(t.transfer())
                        .number(t.cashCount())
                        .number(t.promptpayCount())
                        .number(t.transferCount())
                        .endRow();
            }
        });
    }

    // R6: one row per (bucket, product) with that bucket's opening and closing.
    public ResponseEntity<StreamingResponseBody> stock(
            long companyId, Granularity granularity, LocalDate from, LocalDate to, boolean lowOnly) {
        ReportRange range = stock.range(companyId, granularity, from, to);
        return export(
                companyId,
                "stock",
                range,
                STOCK_HEADER,
                () -> readOnly.execute(s -> stock.csvRowCount(companyId, range, lowOnly)),
                csv -> stock.eachCsvLine(companyId, range, lowOnly, line -> {
                    StockReport.Row r = line.row();
                    csv.plain(range.label(line.bucket()))
                            .text(r.name())
                            .text(r.sku())
                            .number(r.opening())
                            .number(r.inQty())
                            .number(r.outQty())
                            .number(r.closing())
                            .number(r.currentQty())
                            .plain(r.low() ? "TRUE" : "FALSE")
                            .endRow();
                }));
    }

    private ResponseEntity<StreamingResponseBody> export(
            long companyId,
            String report,
            ReportRange range,
            List<String> headerKeys,
            LongSupplier rowCount,
            Consumer<CsvWriter> rows) {
        if (!runningOfShop.tryAcquire(companyId)) {
            throw busy();
        }
        if (!running.tryAcquire()) {
            runningOfShop.release(companyId);
            throw busy();
        }
        boolean handedOver = false;
        try {
            long count = rowCount.getAsLong();
            if (count > MAX_ROWS) {
                throw new BusinessException(ErrorCode.EXPORT_TOO_LARGE, Map.of("max", MAX_ROWS, "rows", count));
            }
            // Resolved here: the locale of Accept-Language is bound to the request thread, not the streaming one.
            List<String> header = headerKeys.stream()
                    .map(key -> messages.get("report.csv." + key))
                    .toList();
            audit.record(
                    AuditAction.REPORT_EXPORTED,
                    companyId,
                    "REPORT",
                    null,
                    Map.of(
                            "report",
                            report,
                            "from",
                            range.from().toString(),
                            "to",
                            range.to().toString(),
                            "rows",
                            count));
            StreamingResponseBody body = out -> {
                try {
                    readOnly.executeWithoutResult(s -> {
                        try (CsvWriter csv = CsvWriter.open(out)) {
                            header.forEach(csv::plain);
                            csv.endRow();
                            rows.accept(csv);
                        }
                    });
                } finally {
                    release(companyId);
                }
            };
            String filename = report + "-" + range.from() + "_" + range.to() + ".csv";
            ResponseEntity<StreamingResponseBody> response = ResponseEntity.ok()
                    .contentType(CSV)
                    .cacheControl(CacheControl.noStore())
                    .header(
                            HttpHeaders.CONTENT_DISPOSITION,
                            ContentDisposition.attachment()
                                    .filename(filename)
                                    .build()
                                    .toString())
                    .body(body);
            handedOver = true;
            return response;
        } finally {
            // Spring runs the body exactly once after this returns; it releases the permits when it is done.
            if (!handedOver) {
                release(companyId);
            }
        }
    }

    private void release(long companyId) {
        running.release();
        runningOfShop.release(companyId);
    }

    private static BusinessException busy() {
        return new BusinessException(ErrorCode.RATE_LIMITED, Map.of("retryAfterSeconds", RETRY_AFTER_SECONDS));
    }
}
