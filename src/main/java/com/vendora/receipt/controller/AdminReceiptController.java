package com.vendora.receipt.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.tenant.TenantContext;
import com.vendora.receipt.dto.AdminReceipt;
import com.vendora.receipt.dto.ReceiptPrint;
import com.vendora.receipt.service.ReceiptService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// RC1, RC2 (design ITER5 §4). A receipt can be voided later, so no cache may keep one.
@RestController
@RequestMapping("/api/v1/admin/receipts")
@PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
public class AdminReceiptController {

    private final ReceiptService receipts;

    public AdminReceiptController(ReceiptService receipts) {
        this.receipts = receipts;
    }

    @GetMapping("/{billId}")
    public ResponseEntity<ApiResponse<AdminReceipt>> latestOfBill(@PathVariable long billId) {
        return noStore(ApiResponse.success(receipts.admin(TenantContext.require(), billId)));
    }

    // No body. Only after staff confirm that the receipt came out of the printer (design §9.1).
    @PostMapping("/{receiptId}/printed")
    public ResponseEntity<ApiResponse<ReceiptPrint>> printed(@PathVariable long receiptId) {
        return noStore(ApiResponse.success(receipts.printed(TenantContext.require(), receiptId)));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
