package com.vendora.payment.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import com.vendora.ordering.model.ManualDiscountType;
import com.vendora.ordering.service.StaffBillDiscounts;
import com.vendora.payment.dto.AdminBill;
import com.vendora.payment.dto.BillMemberRequest;
import com.vendora.payment.dto.ManualDiscountRequest;
import com.vendora.payment.service.AdminPaymentService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// BL1-BL4 (design ITER6 §11): the member, the special discount and the redeemed points of a bill, by the shop admin
// or an employee. The service checks the role again for the employee's caps (design §2 rule 4). Answers with the
// bill and its payments, like P7-P9, so the pay dialog gets the total and the payments at once.
@RestController
@RequestMapping("/api/v1/admin/bills/{billId}")
@PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
public class AdminBillDiscountController {

    private static final MessageKey SAVED = MessageKey.of("success.discount.saved");

    private final StaffBillDiscounts discounts;
    private final AdminPaymentService views;

    public AdminBillDiscountController(StaffBillDiscounts discounts, AdminPaymentService views) {
        this.discounts = discounts;
        this.views = views;
    }

    @PatchMapping("/customer")
    public ResponseEntity<ApiResponse<AdminBill>> changeMember(
            @PathVariable long billId, @Valid @RequestBody BillMemberRequest body) {
        long cid = TenantContext.require();
        CurrentPrincipal staff = SecurityUtils.current();
        discounts.changeMember(cid, staff, billId, body.customerId(), body.version());
        return respond(views.bill(cid, staff, billId), MessageKey.of("success.saved"));
    }

    @PutMapping("/manual-discount")
    public ResponseEntity<ApiResponse<AdminBill>> setManualDiscount(
            @PathVariable long billId, @Valid @RequestBody ManualDiscountRequest body) {
        long cid = TenantContext.require();
        CurrentPrincipal staff = SecurityUtils.current();
        discounts.setManualDiscount(
                cid,
                staff,
                billId,
                ManualDiscountType.valueOf(body.type()),
                body.value(),
                body.reason(),
                body.version());
        return respond(views.bill(cid, staff, billId), SAVED);
    }

    @DeleteMapping("/manual-discount")
    public ResponseEntity<ApiResponse<AdminBill>> removeManualDiscount(
            @PathVariable long billId, @RequestParam int version) {
        long cid = TenantContext.require();
        CurrentPrincipal staff = SecurityUtils.current();
        discounts.removeManualDiscount(cid, staff, billId, version);
        return respond(views.bill(cid, staff, billId), SAVED);
    }

    // Gives the redeemed points back to the member of the bill; staff never redeem for a member.
    @DeleteMapping("/points")
    public ResponseEntity<ApiResponse<AdminBill>> removePoints(@PathVariable long billId, @RequestParam int version) {
        long cid = TenantContext.require();
        CurrentPrincipal staff = SecurityUtils.current();
        discounts.removePoints(cid, staff, billId, version);
        return respond(views.bill(cid, staff, billId), MessageKey.of("success.saved"));
    }

    private static <T> ResponseEntity<ApiResponse<T>> respond(T data, MessageKey message) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(data, message));
    }
}
