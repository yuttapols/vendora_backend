package com.vendora.receipt.controller;

import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.tenant.TenantContext;
import com.vendora.receipt.dto.PublicReceipt;
import com.vendora.receipt.service.ReceiptService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// RC3 (design ITER5 §4): the online receipt, opened with the bill's public token. The shop comes from the slug
// (TenantFilter); a token of another shop is a 404. A receipt can be voided later, so no cache may keep it.
@RestController
@RequestMapping("/api/v1/public/shops/{slug}/receipts")
@PreAuthorize("permitAll()")
public class PublicReceiptController {

    private final ReceiptService receipts;

    public PublicReceiptController(ReceiptService receipts) {
        this.receipts = receipts;
    }

    @GetMapping("/{billToken}")
    @RateLimited(RateLimitRule.PUBLIC_TOKEN_GET)
    public ResponseEntity<ApiResponse<PublicReceipt>> receipt(
            @PathVariable String slug, @PathVariable String billToken) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(receipts.forCustomer(TenantContext.require(), billToken)));
    }
}
