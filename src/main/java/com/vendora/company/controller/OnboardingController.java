package com.vendora.company.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.SecurityUtils;
import com.vendora.company.dto.OnboardingStatusDto;
import com.vendora.company.service.OnboardingService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/onboarding")
@PreAuthorize("hasRole('ADMIN_COMPANY')")
public class OnboardingController {

    private final OnboardingService onboarding;

    public OnboardingController(OnboardingService onboarding) {
        this.onboarding = onboarding;
    }

    @GetMapping
    public ApiResponse<OnboardingStatusDto> status() {
        return ApiResponse.success(onboarding.status(SecurityUtils.currentCompanyId()));
    }

    @PostMapping("/publish")
    public ApiResponse<OnboardingStatusDto> publish() {
        return ApiResponse.success(
                onboarding.publish(SecurityUtils.currentCompanyId()), MessageKey.of("success.shop.published"));
    }
}
