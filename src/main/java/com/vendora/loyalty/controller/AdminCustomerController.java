package com.vendora.loyalty.controller;

import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.CursorResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import com.vendora.loyalty.dto.CustomerDetail;
import com.vendora.loyalty.dto.CustomerRow;
import com.vendora.loyalty.dto.PointRow;
import com.vendora.loyalty.dto.PointsAdjustRequest;
import com.vendora.loyalty.service.AdminCustomerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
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

// CU1-CU4 (design ITER6 §9.1, §11). The list is for the shop admin and employees (masked for employees, by the
// service); the member, the history and the adjustment are for the shop admin only. Responses hold personal data,
// so no cache may store them.
@RestController
@RequestMapping("/api/v1/admin/customers")
@PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
public class AdminCustomerController {

    private final AdminCustomerService customers;

    public AdminCustomerController(AdminCustomerService customers) {
        this.customers = customers;
    }

    // CUSTOMER_SEARCH counts every page, so the list of a shop cannot be pulled at speed.
    @GetMapping
    @RateLimited(RateLimitRule.CUSTOMER_SEARCH)
    public ResponseEntity<ApiResponse<CursorResponse<CustomerRow>>> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) @Size(max = 100, message = "{validation.maxLength}") String cursor) {
        return noStore(customers.list(TenantContext.require(), SecurityUtils.current(), q, cursor));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN_COMPANY')")
    public ResponseEntity<ApiResponse<CustomerDetail>> detail(@PathVariable long id) {
        return noStore(customers.detail(TenantContext.require(), id));
    }

    @GetMapping("/{id}/points")
    @PreAuthorize("hasRole('ADMIN_COMPANY')")
    public ResponseEntity<ApiResponse<CursorResponse<PointRow>>> history(
            @PathVariable long id,
            @RequestParam(required = false) @Size(max = 100, message = "{validation.maxLength}") String cursor) {
        return noStore(customers.history(TenantContext.require(), id, cursor));
    }

    @PostMapping("/{id}/points/adjust")
    @PreAuthorize("hasRole('ADMIN_COMPANY')")
    public ResponseEntity<ApiResponse<CustomerDetail>> adjust(
            @PathVariable long id, @Valid @RequestBody PointsAdjustRequest body) {
        CustomerDetail detail =
                customers.adjust(TenantContext.require(), SecurityUtils.current(), id, body.points(), body.note());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(detail, MessageKey.of("success.points.adjusted")));
    }

    private static <T> ResponseEntity<ApiResponse<T>> noStore(T data) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(data));
    }
}
