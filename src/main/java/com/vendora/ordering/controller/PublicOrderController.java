package com.vendora.ordering.controller;

import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.CursorResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.tenant.TenantContext;
import com.vendora.common.web.CookieRequestGuard;
import com.vendora.ordering.dto.MyOrderDto;
import com.vendora.ordering.dto.OrderTrackingDto;
import com.vendora.ordering.dto.QueueOrderRequest;
import com.vendora.ordering.dto.QueueOrderResponse;
import com.vendora.ordering.model.OrderActor;
import com.vendora.ordering.service.CustomerOrderService;
import com.vendora.ordering.service.OrderStatusService;
import com.vendora.ordering.service.QueueOrderService;
import com.vendora.ordering.web.OrderActorResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// Type A storefront. TenantFilter has already turned the slug into the tenant; tokens are looked up inside it.
// Every response carries a token, so none may be stored by a cache.
@RestController
@RequestMapping("/api/v1/public/shops/{slug}")
@PreAuthorize("permitAll()")
public class PublicOrderController {

    private final QueueOrderService queueOrders;
    private final CustomerOrderService customerOrders;
    private final OrderStatusService status;
    private final OrderActorResolver actors;
    private final CookieRequestGuard cookieGuard;

    public PublicOrderController(
            QueueOrderService queueOrders,
            CustomerOrderService customerOrders,
            OrderStatusService status,
            OrderActorResolver actors,
            CookieRequestGuard cookieGuard) {
        this.queueOrders = queueOrders;
        this.customerOrders = customerOrders;
        this.status = status;
        this.actors = actors;
        this.cookieGuard = cookieGuard;
    }

    // 201 for a new order, 200 when the same request was already accepted.
    @PostMapping("/orders")
    @RateLimited({RateLimitRule.ORDER_IP_MINUTE, RateLimitRule.ORDER_IP_HOUR})
    public ResponseEntity<ApiResponse<QueueOrderResponse>> place(
            @PathVariable String slug,
            @RequestHeader("Idempotency-Key") UUID idempotencyKey,
            @Valid @RequestBody QueueOrderRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        cookieGuard.require(request);
        OrderActor actor = actors.resolve(request, response);
        QueueOrderService.Result result = queueOrders.place(TenantContext.require(), actor, idempotencyKey, body);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(result.order(), MessageKey.of("success.order.placed")));
    }

    @GetMapping("/orders/{orderToken}")
    @RateLimited(RateLimitRule.PUBLIC_TOKEN_GET)
    public ResponseEntity<ApiResponse<OrderTrackingDto>> track(
            @PathVariable String slug, @PathVariable String orderToken, HttpServletRequest request) {
        return noStore(customerOrders.track(TenantContext.require(), orderToken, actors.peek(request)));
    }

    @PostMapping("/orders/{orderToken}/cancel")
    @RateLimited(RateLimitRule.ORDER_CANCEL)
    public ResponseEntity<ApiResponse<OrderTrackingDto>> cancel(
            @PathVariable String slug, @PathVariable String orderToken, HttpServletRequest request) {
        cookieGuard.require(request);
        OrderActor actor = actors.peek(request);
        status.cancelByCustomer(TenantContext.require(), actor, orderToken);
        return noStore(customerOrders.track(TenantContext.require(), orderToken, actor));
    }

    @GetMapping("/my-orders")
    @RateLimited(RateLimitRule.PUBLIC_TOKEN_GET)
    public ResponseEntity<ApiResponse<CursorResponse<MyOrderDto>>> mine(
            @PathVariable String slug,
            @RequestParam(required = false) @Size(max = 100, message = "{validation.maxLength}") String cursor,
            @RequestParam(defaultValue = "20")
                    @Min(value = 1, message = "{validation.min}")
                    @Max(value = 50, message = "{validation.max}")
                    int size,
            HttpServletRequest request) {
        return noStore(customerOrders.mine(TenantContext.require(), actors.peek(request), cursor, size));
    }

    private static <T> ResponseEntity<ApiResponse<T>> noStore(T data) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(data));
    }
}
