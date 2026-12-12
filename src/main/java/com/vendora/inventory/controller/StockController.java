package com.vendora.inventory.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.CursorResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.response.PageResponse;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import com.vendora.common.web.Text;
import com.vendora.inventory.dto.StockAdjustRequest;
import com.vendora.inventory.dto.StockAdjustResult;
import com.vendora.inventory.dto.StockItemDto;
import com.vendora.inventory.dto.StockMovementDto;
import com.vendora.inventory.service.StockHistoryService;
import com.vendora.inventory.service.StockService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// Employees may adjust only when the shop allows it; the service checks that setting on every call.
@RestController
@RequestMapping("/api/v1/admin/stock")
@PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
public class StockController {

    private final StockService stock;
    private final StockHistoryService history;

    public StockController(StockService stock, StockHistoryService history) {
        this.stock = stock;
        this.history = history;
    }

    @GetMapping
    public ApiResponse<PageResponse<StockItemDto>> list(
            @RequestParam(required = false) Boolean lowOnly,
            @RequestParam(required = false) @Size(max = 100, message = "{validation.maxLength}") String q,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "{validation.min}") int page,
            @RequestParam(defaultValue = "20")
                    @Min(value = 1, message = "{validation.min}")
                    @Max(value = 100, message = "{validation.max}")
                    int size) {
        return ApiResponse.success(
                stock.list(TenantContext.require(), Boolean.TRUE.equals(lowOnly), Text.trimToNull(q), page, size));
    }

    @PostMapping("/{productId}/adjust")
    public ApiResponse<StockAdjustResult> adjust(
            @PathVariable Long productId, @Valid @RequestBody StockAdjustRequest body) {
        return ApiResponse.success(
                stock.adjust(TenantContext.require(), SecurityUtils.current(), productId, body),
                MessageKey.of("success.saved"));
    }

    @GetMapping("/movements")
    public ApiResponse<CursorResponse<StockMovementDto>> movements(
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false)
                    @Pattern(regexp = "ORDER_ACCEPTED|ORDER_CANCELLED|RESTOCK|ADJUST", message = "{validation.oneOf}")
                    String reason,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) @Size(max = 100, message = "{validation.maxLength}") String cursor,
            @RequestParam(defaultValue = "50")
                    @Min(value = 1, message = "{validation.min}")
                    @Max(value = 100, message = "{validation.max}")
                    int size) {
        return ApiResponse.success(history.page(TenantContext.require(), productId, reason, from, to, cursor, size));
    }
}
