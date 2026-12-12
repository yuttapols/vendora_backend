package com.vendora.company.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.SecurityUtils;
import com.vendora.company.dto.BusinessHourDto;
import com.vendora.company.dto.OpenStateRequest;
import com.vendora.company.dto.PaymentSettingsDto;
import com.vendora.company.dto.ProfileDto;
import com.vendora.company.dto.ThemeDto;
import com.vendora.company.service.CompanySettingsService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/settings")
@PreAuthorize("hasRole('ADMIN_COMPANY')")
public class SettingsController {

    private static final MessageKey SAVED = MessageKey.of("success.saved");

    private final CompanySettingsService settings;

    public SettingsController(CompanySettingsService settings) {
        this.settings = settings;
    }

    @GetMapping("/profile")
    public ApiResponse<ProfileDto> profile() {
        return ApiResponse.success(settings.profile(SecurityUtils.currentCompanyId()));
    }

    @PutMapping("/profile")
    public ApiResponse<ProfileDto> updateProfile(@Valid @RequestBody ProfileDto body) {
        return ApiResponse.success(settings.updateProfile(SecurityUtils.currentCompanyId(), body), SAVED);
    }

    @GetMapping("/business-hours")
    public ApiResponse<List<BusinessHourDto>> businessHours() {
        return ApiResponse.success(settings.businessHours(SecurityUtils.currentCompanyId()));
    }

    @PutMapping("/business-hours")
    public ApiResponse<List<BusinessHourDto>> updateBusinessHours(@RequestBody List<BusinessHourDto> body) {
        return ApiResponse.success(settings.updateBusinessHours(SecurityUtils.currentCompanyId(), body), SAVED);
    }

    @PutMapping("/open-state")
    @PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
    public ApiResponse<Void> updateOpenState(@Valid @RequestBody OpenStateRequest body) {
        settings.updateOpenState(SecurityUtils.currentCompanyId(), body.temporarilyClosed());
        return ApiResponse.success(null, SAVED);
    }

    @GetMapping("/payment")
    public ApiResponse<PaymentSettingsDto> payment() {
        return ApiResponse.success(settings.payment(SecurityUtils.currentCompanyId()));
    }

    @PutMapping("/payment")
    public ApiResponse<PaymentSettingsDto> updatePayment(@Valid @RequestBody PaymentSettingsDto body) {
        return ApiResponse.success(settings.updatePayment(SecurityUtils.currentCompanyId(), body), SAVED);
    }

    @GetMapping("/theme")
    public ApiResponse<ThemeDto> theme() {
        return ApiResponse.success(settings.theme(SecurityUtils.currentCompanyId()));
    }

    @PutMapping("/theme")
    public ApiResponse<ThemeDto> updateTheme(@Valid @RequestBody ThemeDto body) {
        return ApiResponse.success(settings.updateTheme(SecurityUtils.currentCompanyId(), body), SAVED);
    }
}
