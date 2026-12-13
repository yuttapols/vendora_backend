package com.vendora.payment.controller;

import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import com.vendora.common.web.CookieRequestGuard;
import com.vendora.ordering.dto.BillView;
import com.vendora.ordering.model.OrderActor;
import com.vendora.ordering.service.BillAccess;
import com.vendora.ordering.web.OrderActorResolver;
import com.vendora.payment.dto.PaymentInstructionsDto;
import com.vendora.payment.dto.PaymentRequest;
import com.vendora.payment.service.BillPaymentService;
import com.vendora.payment.service.SlipService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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
import org.springframework.web.multipart.MultipartFile;

// Paying a bill from the storefront. The bill token is the key; it is looked up inside the shop of the slug.
@RestController
@RequestMapping("/api/v1/public/shops/{slug}/bills/{billToken}")
@PreAuthorize("permitAll()")
public class PublicPaymentController {

    private final BillPaymentService payments;
    private final SlipService slips;
    private final BillAccess bills;
    private final OrderActorResolver actors;
    private final CookieRequestGuard cookieGuard;

    public PublicPaymentController(
            BillPaymentService payments,
            SlipService slips,
            BillAccess bills,
            OrderActorResolver actors,
            CookieRequestGuard cookieGuard) {
        this.payments = payments;
        this.slips = slips;
        this.bills = bills;
        this.actors = actors;
        this.cookieGuard = cookieGuard;
    }

    @GetMapping("/payment-instructions")
    @RateLimited(RateLimitRule.PUBLIC_TOKEN_GET)
    public ResponseEntity<ApiResponse<PaymentInstructionsDto>> instructions(
            @PathVariable String slug, @PathVariable String billToken, @RequestParam(required = false) String method) {
        return noStore(
                HttpStatus.OK, ApiResponse.success(payments.instructions(TenantContext.require(), billToken, method)));
    }

    // 201 for a new payment, 200 when the same request was already accepted. The limit per bill is in the service;
    // the one per address here is for guessed tokens, which never get that far.
    @PostMapping("/payments")
    @RateLimited(RateLimitRule.PUBLIC_TOKEN_GET)
    public ResponseEntity<ApiResponse<BillView>> submit(
            @PathVariable String slug,
            @PathVariable String billToken,
            @RequestHeader("Idempotency-Key") UUID idempotencyKey,
            @Valid @RequestBody PaymentRequest body,
            HttpServletRequest request) {
        cookieGuard.require(request);
        BillPaymentService.Result result = payments.submit(
                TenantContext.require(), actors.peek(request), billToken, idempotencyKey, body.method());
        return noStore(
                result.created() ? HttpStatus.CREATED : HttpStatus.OK,
                ApiResponse.success(result.bill(), MessageKey.of("success.payment.submitted")));
    }

    // SlipUploadGuard has checked the origin, the limits and the payment before the file was read.
    @PostMapping(path = "/payments/{paymentId}/slip", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<BillView>> slip(
            @PathVariable String slug,
            @PathVariable String billToken,
            @PathVariable long paymentId,
            @RequestParam(name = "file", required = false) MultipartFile file,
            HttpServletRequest request) {
        long companyId = TenantContext.require();
        OrderActor actor = actors.peek(request);
        // A staff token or a member of another shop counts as a guest, so its id is never stored with the slip.
        long billId = slips.attach(
                companyId, actor.isCustomer() ? SecurityUtils.current() : null, billToken, paymentId, file);
        return noStore(
                HttpStatus.OK,
                ApiResponse.success(bills.view(companyId, billId, actor), MessageKey.of("success.saved")));
    }

    private static <T> ResponseEntity<T> noStore(HttpStatus status, T body) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(body);
    }
}
