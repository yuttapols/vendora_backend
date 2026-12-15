package com.vendora.ordering.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.CursorResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import com.vendora.ordering.dto.AdminOrderDto;
import com.vendora.ordering.dto.AdminOrderRow;
import com.vendora.ordering.dto.CancelOrderRequest;
import com.vendora.ordering.dto.KitchenTicket;
import com.vendora.ordering.dto.OrderVersionRequest;
import com.vendora.ordering.service.AdminOrderService;
import com.vendora.ordering.service.KitchenTicketService;
import com.vendora.ordering.service.OrderStatusService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/orders")
@PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
public class AdminOrderController {

    private static final MessageKey SAVED = MessageKey.of("success.saved");
    private static final String STATUSES = "PLACED|PREPARING|READY|SERVED|COMPLETED|CANCELLED";
    private static final String PAYMENT_STATUSES = "UNPAID|PENDING|PAID";

    private final AdminOrderService orders;
    private final OrderStatusService status;
    private final KitchenTicketService tickets;

    public AdminOrderController(AdminOrderService orders, OrderStatusService status, KitchenTicketService tickets) {
        this.orders = orders;
        this.status = status;
        this.tickets = tickets;
    }

    @GetMapping
    public ApiResponse<CursorResponse<AdminOrderRow>> list(
            @RequestParam(name = "status", required = false) @Size(max = 6, message = "{validation.size}")
                    List<@Pattern(regexp = STATUSES, message = "{validation.oneOf}") String> statuses,
            @RequestParam(required = false) @Pattern(regexp = "QUEUE|TABLE", message = "{validation.oneOf}")
                    String channel,
            @RequestParam(name = "paymentStatus", required = false) @Size(max = 3, message = "{validation.size}")
                    List<@Pattern(regexp = PAYMENT_STATUSES, message = "{validation.oneOf}") String> paymentStatuses,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            // Length and characters are checked after strip by HistoryQuery; this only stops huge values early.
            @RequestParam(required = false) @Size(max = 200, message = "{validation.maxLength}") String q,
            @RequestParam(required = false) @Size(max = 100, message = "{validation.maxLength}") String cursor,
            @RequestParam(defaultValue = "50")
                    @Min(value = 1, message = "{validation.min}")
                    @Max(value = 100, message = "{validation.max}")
                    int size) {
        return ApiResponse.success(orders.list(
                TenantContext.require(),
                statuses,
                channel,
                paymentStatuses,
                from,
                to,
                q,
                cursor,
                size,
                SecurityUtils.current()));
    }

    @GetMapping("/{id}")
    public ApiResponse<AdminOrderDto> detail(@PathVariable Long id) {
        return ApiResponse.success(orders.detail(TenantContext.require(), id, SecurityUtils.current()));
    }

    // TK1 (design ITER5 §4.2). Holds the order's public token (the QR code), so no cache may keep it.
    @GetMapping("/{id}/ticket")
    public ResponseEntity<ApiResponse<KitchenTicket>> ticket(@PathVariable Long id) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(tickets.ticket(TenantContext.require(), id)));
    }

    @PostMapping("/{id}/accept")
    public ApiResponse<AdminOrderDto> accept(@PathVariable Long id, @Valid @RequestBody OrderVersionRequest body) {
        return ApiResponse.success(
                status.accept(TenantContext.require(), SecurityUtils.current(), id, body.version()), SAVED);
    }

    @PostMapping("/{id}/ready")
    public ApiResponse<AdminOrderDto> ready(@PathVariable Long id, @Valid @RequestBody OrderVersionRequest body) {
        return ApiResponse.success(
                status.ready(TenantContext.require(), SecurityUtils.current(), id, body.version()), SAVED);
    }

    @PostMapping("/{id}/complete")
    public ApiResponse<AdminOrderDto> complete(@PathVariable Long id, @Valid @RequestBody OrderVersionRequest body) {
        return ApiResponse.success(
                status.complete(TenantContext.require(), SecurityUtils.current(), id, body.version()), SAVED);
    }

    @PostMapping("/{id}/serve")
    public ApiResponse<AdminOrderDto> serve(@PathVariable Long id, @Valid @RequestBody OrderVersionRequest body) {
        return ApiResponse.success(
                status.serve(TenantContext.require(), SecurityUtils.current(), id, body.version()), SAVED);
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<AdminOrderDto> cancel(@PathVariable Long id, @Valid @RequestBody CancelOrderRequest body) {
        return ApiResponse.success(
                status.cancel(TenantContext.require(), SecurityUtils.current(), id, body.version(), body.reason()),
                SAVED);
    }
}
