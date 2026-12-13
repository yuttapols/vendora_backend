package com.vendora.report.controller;

import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import com.vendora.report.dto.DashboardDto;
import com.vendora.report.dto.SalesReport;
import com.vendora.report.dto.StockReport;
import com.vendora.report.dto.TopProduct;
import com.vendora.report.model.Granularity;
import com.vendora.report.service.DashboardService;
import com.vendora.report.service.ReportExports;
import com.vendora.report.service.SalesReportService;
import com.vendora.report.service.StockReportService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

// Design ITER4 §5.3 R1-R6 and §2: employees see the dashboard always (money only if the shop allows), sales and
// top products only if the shop allows (checked in the service from the DB), never exports or stock reports.
// companyId always comes from the token's tenant. Every response carries Cache-Control: no-store.
@RestController
@RequestMapping("/api/v1/admin/reports")
@PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
public class ReportController {

    private final DashboardService dashboard;
    private final SalesReportService sales;
    private final StockReportService stock;
    private final ReportExports exports;

    public ReportController(
            DashboardService dashboard, SalesReportService sales, StockReportService stock, ReportExports exports) {
        this.dashboard = dashboard;
        this.sales = sales;
        this.stock = stock;
        this.exports = exports;
    }

    @GetMapping("/dashboard")
    public ResponseEntity<ApiResponse<DashboardDto>> dashboard() {
        return noStore(dashboard.dashboard(TenantContext.require(), SecurityUtils.current()));
    }

    @GetMapping("/sales")
    public ResponseEntity<ApiResponse<SalesReport>> sales(
            @RequestParam(defaultValue = "DAY") Granularity granularity,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return noStore(sales.report(TenantContext.require(), SecurityUtils.current(), granularity, from, to));
    }

    @GetMapping("/sales/export")
    @PreAuthorize("hasRole('ADMIN_COMPANY')")
    @RateLimited(RateLimitRule.REPORT_EXPORT)
    public ResponseEntity<StreamingResponseBody> exportSales(
            @RequestParam(defaultValue = "DAY") Granularity granularity,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "SERIES") ReportExports.SalesKind kind) {
        return exports.sales(TenantContext.require(), granularity, from, to, kind);
    }

    @GetMapping("/products")
    public ResponseEntity<ApiResponse<List<TopProduct>>> products(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "net") @Pattern(regexp = "net|quantity", message = "{validation.oneOf}")
                    String sort,
            @RequestParam(defaultValue = "20")
                    @Min(value = 1, message = "{validation.min}")
                    @Max(value = 100, message = "{validation.max}")
                    int limit) {
        return noStore(sales.topProducts(
                TenantContext.require(), SecurityUtils.current(), from, to, "quantity".equals(sort), limit));
    }

    @GetMapping("/stock")
    @PreAuthorize("hasRole('ADMIN_COMPANY')")
    public ResponseEntity<ApiResponse<StockReport>> stock(
            @RequestParam(defaultValue = "DAY") Granularity granularity,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "false") boolean lowOnly) {
        return noStore(stock.report(TenantContext.require(), granularity, from, to, lowOnly));
    }

    @GetMapping("/stock/export")
    @PreAuthorize("hasRole('ADMIN_COMPANY')")
    @RateLimited(RateLimitRule.REPORT_EXPORT)
    public ResponseEntity<StreamingResponseBody> exportStock(
            @RequestParam(defaultValue = "DAY") Granularity granularity,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "false") boolean lowOnly) {
        return exports.stock(TenantContext.require(), granularity, from, to, lowOnly);
    }

    private static <T> ResponseEntity<ApiResponse<T>> noStore(T data) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(data));
    }
}
