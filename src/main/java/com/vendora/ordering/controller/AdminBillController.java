package com.vendora.ordering.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import com.vendora.ordering.dto.VoidBillRequest;
import com.vendora.ordering.service.OrderStatusService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/bills")
@PreAuthorize("hasRole('ADMIN_COMPANY')")
public class AdminBillController {

    private final OrderStatusService status;

    public AdminBillController(OrderStatusService status) {
        this.status = status;
    }

    @PostMapping("/{id}/void")
    public ApiResponse<Void> voidBill(@PathVariable Long id, @Valid @RequestBody VoidBillRequest body) {
        status.voidBill(TenantContext.require(), SecurityUtils.current(), id, body.reason());
        return ApiResponse.success(null, MessageKey.of("success.saved"));
    }
}
