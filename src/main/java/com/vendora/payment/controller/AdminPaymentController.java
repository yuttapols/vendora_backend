package com.vendora.payment.controller;

import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.CursorResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import com.vendora.image.model.SlipContent;
import com.vendora.payment.dto.AdminPaymentRow;
import com.vendora.payment.dto.PaymentReasonRequest;
import com.vendora.payment.dto.PaymentVersionRequest;
import com.vendora.payment.service.AdminPaymentService;
import com.vendora.payment.service.PaymentConfirmation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// P1-P6 (design ITER4 §3.4). Every response holds money or personal data, so none may be cached.
@RestController
@RequestMapping("/api/v1/admin/payments")
@PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
public class AdminPaymentController {

    private static final String STATUSES = "PENDING|PAID|REJECTED|VOIDED";
    private static final String METHODS = "CASH|PROMPTPAY|BANK_TRANSFER";

    private final AdminPaymentService payments;
    private final PaymentConfirmation confirmation;

    public AdminPaymentController(AdminPaymentService payments, PaymentConfirmation confirmation) {
        this.payments = payments;
        this.confirmation = confirmation;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<CursorResponse<AdminPaymentRow>>> list(
            @RequestParam(name = "status", required = false) @Size(max = 4, message = "{validation.size}")
                    List<@Pattern(regexp = STATUSES, message = "{validation.oneOf}") String> statuses,
            @RequestParam(name = "method", required = false) @Size(max = 3, message = "{validation.size}")
                    List<@Pattern(regexp = METHODS, message = "{validation.oneOf}") String> methods,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) @Size(max = 40, message = "{validation.maxLength}") String q,
            @RequestParam(required = false) @Size(max = 100, message = "{validation.maxLength}") String cursor,
            @RequestParam(defaultValue = "50")
                    @Min(value = 1, message = "{validation.min}")
                    @Max(value = 100, message = "{validation.max}")
                    int size) {
        return noStore(ApiResponse.success(payments.list(
                TenantContext.require(), SecurityUtils.current(), statuses, methods, from, to, q, cursor, size)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<AdminPaymentRow>> detail(@PathVariable long id) {
        return noStore(ApiResponse.success(payments.detail(TenantContext.require(), SecurityUtils.current(), id)));
    }

    // Bytes, never a URL: the signed link lives 60 seconds inside the server only (design ITER4 §3.3).
    @GetMapping("/{id}/slip")
    @RateLimited(RateLimitRule.SLIP_VIEW)
    public ResponseEntity<byte[]> slip(@PathVariable long id) {
        SlipContent slip = payments.slip(TenantContext.require(), id);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().cachePrivate())
                .contentType(MediaType.parseMediaType(slip.contentType()))
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .body(slip.bytes());
    }

    @PostMapping("/{id}/confirm")
    public ResponseEntity<ApiResponse<AdminPaymentRow>> confirm(
            @PathVariable long id, @Valid @RequestBody PaymentVersionRequest body) {
        return noStore(ApiResponse.success(
                confirmation.confirm(TenantContext.require(), SecurityUtils.current(), id, body.version()),
                MessageKey.of("success.payment.confirmed")));
    }

    @PostMapping("/{id}/reject")
    public ResponseEntity<ApiResponse<AdminPaymentRow>> reject(
            @PathVariable long id, @Valid @RequestBody PaymentReasonRequest body) {
        return noStore(ApiResponse.success(
                confirmation.reject(
                        TenantContext.require(), SecurityUtils.current(), id, body.version(), body.reason()),
                MessageKey.of("success.payment.rejected")));
    }

    // BR-PM7: the owner only.
    @PostMapping("/{id}/void")
    @PreAuthorize("hasRole('ADMIN_COMPANY')")
    public ResponseEntity<ApiResponse<AdminPaymentRow>> voidPaid(
            @PathVariable long id, @Valid @RequestBody PaymentReasonRequest body) {
        return noStore(ApiResponse.success(
                confirmation.voidPaid(
                        TenantContext.require(), SecurityUtils.current(), id, body.version(), body.reason()),
                MessageKey.of("success.payment.voided")));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.status(HttpStatus.OK)
                .cacheControl(CacheControl.noStore())
                .body(body);
    }
}
