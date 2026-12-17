package com.vendora.ordering.controller;

import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import com.vendora.ordering.dto.RedeemInfo;
import com.vendora.ordering.dto.RedeemPointsRequest;
import com.vendora.ordering.dto.RedeemResult;
import com.vendora.ordering.service.CustomerBillPoints;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// CP2-CP4 (design ITER6 §11). Members only: TenantFilter has already rejected a member token of another shop
// (ER-001-013), and the member is the subject of the token. Staff cannot redeem for a member (G0 rule 3).
@RestController
@RequestMapping("/api/v1/customer/shops/{slug}/bills/{billToken}/points")
@PreAuthorize("hasRole('CUSTOMER')")
public class CustomerBillController {

    private final CustomerBillPoints points;

    public CustomerBillController(CustomerBillPoints points) {
        this.points = points;
    }

    @GetMapping
    @RateLimited(RateLimitRule.PUBLIC_TOKEN_GET)
    public ResponseEntity<ApiResponse<RedeemInfo>> info(@PathVariable String slug, @PathVariable String billToken) {
        return noStore(
                points.info(TenantContext.require(), SecurityUtils.current().id(), billToken), null);
    }

    @PutMapping
    public ResponseEntity<ApiResponse<RedeemResult>> redeem(
            @PathVariable String slug, @PathVariable String billToken, @Valid @RequestBody RedeemPointsRequest body) {
        return noStore(
                points.redeem(TenantContext.require(), SecurityUtils.current().id(), billToken, body.points()),
                MessageKey.of("success.saved"));
    }

    @DeleteMapping
    public ResponseEntity<ApiResponse<RedeemResult>> remove(@PathVariable String slug, @PathVariable String billToken) {
        return noStore(
                points.remove(TenantContext.require(), SecurityUtils.current().id(), billToken),
                MessageKey.of("success.saved"));
    }

    // Every response carries the bill token.
    private static <T> ResponseEntity<ApiResponse<T>> noStore(T data, MessageKey message) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(message == null ? ApiResponse.success(data) : ApiResponse.success(data, message));
    }
}
