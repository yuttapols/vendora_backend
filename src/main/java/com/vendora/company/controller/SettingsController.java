package com.vendora.company.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.SecurityUtils;
import com.vendora.company.dto.BusinessHourDto;
import com.vendora.company.dto.DiscountSettingsDto;
import com.vendora.company.dto.LogoDto;
import com.vendora.company.dto.OpenStateRequest;
import com.vendora.company.dto.OrderingSettingsDto;
import com.vendora.company.dto.PaymentSettingsDto;
import com.vendora.company.dto.PointsSettingsDto;
import com.vendora.company.dto.ProfileDto;
import com.vendora.company.dto.ReceiptSettingsDto;
import com.vendora.company.dto.ThemeDto;
import com.vendora.company.service.CompanyLogoService;
import com.vendora.company.service.CompanySettingsService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/admin/settings")
@PreAuthorize("hasRole('ADMIN_COMPANY')")
public class SettingsController {

    private static final MessageKey SAVED = MessageKey.of("success.saved");

    private final CompanySettingsService settings;
    private final CompanyLogoService logos;

    public SettingsController(CompanySettingsService settings, CompanyLogoService logos) {
        this.settings = settings;
        this.logos = logos;
    }

    @GetMapping("/profile")
    public ApiResponse<ProfileDto> profile() {
        return ApiResponse.success(settings.profile(SecurityUtils.currentCompanyId()));
    }

    @PutMapping("/profile")
    public ApiResponse<ProfileDto> updateProfile(@Valid @RequestBody ProfileDto body) {
        return ApiResponse.success(settings.updateProfile(SecurityUtils.currentCompanyId(), body), SAVED);
    }

    @GetMapping("/logo")
    public ApiResponse<LogoDto> logo() {
        return ApiResponse.success(logos.logo(SecurityUtils.currentCompanyId()));
    }

    @PostMapping(path = "/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<LogoDto> uploadLogo(@RequestParam(name = "file", required = false) MultipartFile file) {
        return ApiResponse.success(
                logos.change(SecurityUtils.currentCompanyId(), SecurityUtils.current(), file), SAVED);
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

    @GetMapping("/ordering")
    public ApiResponse<OrderingSettingsDto> ordering() {
        return ApiResponse.success(settings.ordering(SecurityUtils.currentCompanyId()));
    }

    @PutMapping("/ordering")
    public ApiResponse<OrderingSettingsDto> updateOrdering(@Valid @RequestBody OrderingSettingsDto body) {
        return ApiResponse.success(settings.updateOrdering(SecurityUtils.currentCompanyId(), body), SAVED);
    }

    // ST1, ST2 (design ITER5 §4): the owner only, like every setting here.
    @GetMapping("/receipt")
    public ApiResponse<ReceiptSettingsDto> receipt() {
        return ApiResponse.success(settings.receiptSettings(SecurityUtils.currentCompanyId()));
    }

    @PutMapping("/receipt")
    public ApiResponse<ReceiptSettingsDto> updateReceipt(@Valid @RequestBody ReceiptSettingsDto body) {
        return ApiResponse.success(settings.updateReceiptSettings(SecurityUtils.currentCompanyId(), body), SAVED);
    }

    // PT1, PT2 (design ITER6 §8): the owner only, like every setting here.
    @GetMapping("/points")
    public ApiResponse<PointsSettingsDto> points() {
        return ApiResponse.success(settings.pointsSettings(SecurityUtils.currentCompanyId()));
    }

    @PutMapping("/points")
    public ApiResponse<PointsSettingsDto> updatePoints(@Valid @RequestBody PointsSettingsDto body) {
        return ApiResponse.success(settings.updatePointsSettings(SecurityUtils.currentCompanyId(), body), SAVED);
    }

    // DS1, DS2 (design ITER6 §7, §8): the caps of an employee's special discount.
    @GetMapping("/discounts")
    public ApiResponse<DiscountSettingsDto> discounts() {
        return ApiResponse.success(settings.discountSettings(SecurityUtils.currentCompanyId()));
    }

    @PutMapping("/discounts")
    public ApiResponse<DiscountSettingsDto> updateDiscounts(@Valid @RequestBody DiscountSettingsDto body) {
        return ApiResponse.success(
                settings.updateDiscountSettings(SecurityUtils.currentCompanyId(), body),
                MessageKey.of("success.discount.saved"));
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
