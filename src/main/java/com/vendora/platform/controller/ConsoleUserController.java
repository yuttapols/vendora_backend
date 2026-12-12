package com.vendora.platform.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.SecurityUtils;
import com.vendora.staff.dto.CreateSuperAdminRequest;
import com.vendora.staff.dto.PatchSuperAdminRequest;
import com.vendora.staff.dto.StaffDto;
import com.vendora.staff.service.SuperAdminService;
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
@RequestMapping("/api/v1/console/users")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class ConsoleUserController {

    private final SuperAdminService superAdmins;

    public ConsoleUserController(SuperAdminService superAdmins) {
        this.superAdmins = superAdmins;
    }

    @GetMapping
    public ApiResponse<List<StaffDto>> list() {
        return ApiResponse.success(superAdmins.list());
    }

    @PostMapping
    public ApiResponse<StaffDto> create(@Valid @RequestBody CreateSuperAdminRequest body) {
        return ApiResponse.success(superAdmins.invite(body), MessageKey.of("success.staff.invited"));
    }

    @PatchMapping("/{id}")
    public ApiResponse<StaffDto> patch(@PathVariable long id, @Valid @RequestBody PatchSuperAdminRequest body) {
        return ApiResponse.success(
                superAdmins.changeStatus(SecurityUtils.currentStaffId(), id, body.status()),
                MessageKey.of("success.staff.updated"));
    }
}
