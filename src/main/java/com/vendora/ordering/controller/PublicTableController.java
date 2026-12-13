package com.vendora.ordering.controller;

import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.tenant.TenantContext;
import com.vendora.common.web.CookieRequestGuard;
import com.vendora.ordering.dto.BillView;
import com.vendora.ordering.dto.RequestBillRequest;
import com.vendora.ordering.dto.TableOrderRequest;
import com.vendora.ordering.dto.TableOrderResponse;
import com.vendora.ordering.dto.TableView;
import com.vendora.ordering.model.OrderActor;
import com.vendora.ordering.service.CustomerOrderService;
import com.vendora.ordering.service.TableOrderService;
import com.vendora.ordering.web.OrderActorResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// Type B storefront, plus the bill page both shop types share. Responses carry tokens, so no cache may keep them.
@RestController
@RequestMapping("/api/v1/public/shops/{slug}")
@PreAuthorize("permitAll()")
public class PublicTableController {

    private final TableOrderService tableOrders;
    private final CustomerOrderService customerOrders;
    private final OrderActorResolver actors;
    private final CookieRequestGuard cookieGuard;

    public PublicTableController(
            TableOrderService tableOrders,
            CustomerOrderService customerOrders,
            OrderActorResolver actors,
            CookieRequestGuard cookieGuard) {
        this.tableOrders = tableOrders;
        this.customerOrders = customerOrders;
        this.actors = actors;
        this.cookieGuard = cookieGuard;
    }

    @GetMapping("/tables/{qrToken}")
    @RateLimited(RateLimitRule.PUBLIC_TOKEN_GET)
    public ResponseEntity<ApiResponse<TableView>> table(@PathVariable String slug, @PathVariable String qrToken) {
        return noStore(HttpStatus.OK, ApiResponse.success(tableOrders.table(TenantContext.require(), qrToken)));
    }

    // 201 for a new order, 200 when the same request was already accepted.
    @PostMapping("/tables/{qrToken}/orders")
    @RateLimited({RateLimitRule.ORDER_IP_MINUTE, RateLimitRule.ORDER_IP_HOUR})
    public ResponseEntity<ApiResponse<TableOrderResponse>> place(
            @PathVariable String slug,
            @PathVariable String qrToken,
            @RequestHeader("Idempotency-Key") UUID idempotencyKey,
            @Valid @RequestBody TableOrderRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        cookieGuard.require(request);
        OrderActor actor = actors.resolve(request, response);
        TableOrderService.Result result =
                tableOrders.place(TenantContext.require(), qrToken, actor, idempotencyKey, body);
        return noStore(
                result.created() ? HttpStatus.CREATED : HttpStatus.OK,
                ApiResponse.success(result.order(), MessageKey.of("success.order.placed")));
    }

    // The limit per table is in the service; the one per address stops guessing of QR tokens.
    @PostMapping("/tables/{qrToken}/request-bill")
    @RateLimited(RateLimitRule.PUBLIC_TOKEN_GET)
    public ResponseEntity<ApiResponse<BillView>> requestBill(
            @PathVariable String slug,
            @PathVariable String qrToken,
            @Valid @RequestBody(required = false) RequestBillRequest body,
            HttpServletRequest request) {
        cookieGuard.require(request);
        String method = body == null ? null : body.paymentMethod();
        return noStore(
                HttpStatus.OK,
                ApiResponse.success(
                        tableOrders.requestBill(TenantContext.require(), qrToken, actors.peek(request), method)));
    }

    @GetMapping("/bills/{billToken}")
    @RateLimited(RateLimitRule.PUBLIC_TOKEN_GET)
    public ResponseEntity<ApiResponse<BillView>> bill(
            @PathVariable String slug, @PathVariable String billToken, HttpServletRequest request) {
        return noStore(
                HttpStatus.OK,
                ApiResponse.success(customerOrders.bill(TenantContext.require(), billToken, actors.peek(request))));
    }

    private static <T> ResponseEntity<ApiResponse<T>> noStore(HttpStatus status, ApiResponse<T> body) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(body);
    }
}
