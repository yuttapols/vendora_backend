package com.vendora.payment.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import com.vendora.payment.dto.AdminBill;
import com.vendora.payment.dto.CashPaymentRequest;
import com.vendora.payment.dto.PaymentRequest;
import com.vendora.payment.service.AdminPaymentService;
import com.vendora.payment.service.PaymentConfirmation;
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

// P7-P9 (design ITER4 §3.4). In the payment module because the bill comes with its payments, which ordering
// cannot read. Shares the path of ordering's AdminBillController (void of a bill), which is owner only.
@RestController
@RequestMapping("/api/v1/admin/bills/{billId}")
@PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
public class AdminBillPaymentController {

    private final AdminPaymentService payments;
    private final PaymentConfirmation confirmation;

    public AdminBillPaymentController(AdminPaymentService payments, PaymentConfirmation confirmation) {
        this.payments = payments;
        this.confirmation = confirmation;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<AdminBill>> bill(@PathVariable long billId) {
        return respond(
                HttpStatus.OK,
                ApiResponse.success(payments.bill(TenantContext.require(), SecurityUtils.current(), billId)));
    }

    // 201 for a new payment, 200 when the same request was already accepted.
    @PostMapping("/payments/cash")
    public ResponseEntity<ApiResponse<AdminBill>> cash(
            @PathVariable long billId,
            @RequestHeader("Idempotency-Key") UUID idempotencyKey,
            @Valid @RequestBody CashPaymentRequest body) {
        PaymentConfirmation.Result result = confirmation.cash(
                TenantContext.require(), SecurityUtils.current(), billId, idempotencyKey, body.cashReceivedSatang());
        return respond(
                result.created() ? HttpStatus.CREATED : HttpStatus.OK,
                ApiResponse.success(result.bill(), MessageKey.of("success.payment.cashReceived")));
    }

    // A PENDING transfer recorded for the customer; it is confirmed like any other (P4).
    @PostMapping("/payments")
    public ResponseEntity<ApiResponse<AdminBill>> submit(
            @PathVariable long billId,
            @RequestHeader("Idempotency-Key") UUID idempotencyKey,
            @Valid @RequestBody PaymentRequest body) {
        PaymentConfirmation.Result result = confirmation.submitForCustomer(
                TenantContext.require(), SecurityUtils.current(), billId, idempotencyKey, body.method());
        return respond(
                result.created() ? HttpStatus.CREATED : HttpStatus.OK,
                ApiResponse.success(result.bill(), MessageKey.of("success.payment.submitted")));
    }

    private static <T> ResponseEntity<T> respond(HttpStatus status, T body) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(body);
    }
}
