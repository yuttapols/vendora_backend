package com.vendora.staff.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.SecurityUtils;
import com.vendora.staff.dto.InviteStaffRequest;
import com.vendora.staff.dto.PatchStaffRequest;
import com.vendora.staff.dto.StaffDto;
import com.vendora.staff.service.StaffService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/staff")
@PreAuthorize("hasRole('ADMIN_COMPANY')")
public class StaffController {

    private final StaffService staff;

    public StaffController(StaffService staff) {
        this.staff = staff;
    }

    @GetMapping
    public ApiResponse<List<StaffDto>> list() {
        return ApiResponse.success(staff.list(SecurityUtils.currentCompanyId()));
    }

    @PostMapping("/invite")
    public ApiResponse<StaffDto> invite(@Valid @RequestBody InviteStaffRequest body) {
        return ApiResponse.success(
                staff.invite(SecurityUtils.currentCompanyId(), body), MessageKey.of("success.staff.invited"));
    }

    @PatchMapping("/{id}")
    public ApiResponse<StaffDto> patch(@PathVariable long id, @Valid @RequestBody PatchStaffRequest body) {
        return ApiResponse.success(
                staff.patch(SecurityUtils.currentCompanyId(), id, body), MessageKey.of("success.staff.updated"));
    }

    @PostMapping("/{id}/resend-invite")
    public ApiResponse<Void> resendInvite(@PathVariable long id) {
        staff.resendInvite(SecurityUtils.currentCompanyId(), id);
        return ApiResponse.success(null, MessageKey.of("success.staff.invited"));
    }
}
