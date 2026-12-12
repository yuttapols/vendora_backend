package com.vendora.company.controller;

import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.company.dto.ResendVerificationRequest;
import com.vendora.company.dto.SignupRequest;
import com.vendora.company.dto.SignupResponse;
import com.vendora.company.dto.SlugAvailabilityResponse;
import com.vendora.company.service.SignupService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/signup")
public class SignupController {

    private final SignupService signupService;

    public SignupController(SignupService signupService) {
        this.signupService = signupService;
    }

    @GetMapping("/slug-availability")
    @PreAuthorize("permitAll()")
    @RateLimited(RateLimitRule.SLUG_AVAILABILITY)
    public ApiResponse<SlugAvailabilityResponse> slugAvailability(@RequestParam String slug) {
        return ApiResponse.success(signupService.availability(slug));
    }

    @PostMapping
    @PreAuthorize("permitAll()")
    @RateLimited(RateLimitRule.SIGNUP)
    public ApiResponse<SignupResponse> signup(@Valid @RequestBody SignupRequest req) {
        return ApiResponse.success(signupService.signup(req), MessageKey.of("success.signup.checkEmail"));
    }

    @PostMapping("/resend-verification")
    @PreAuthorize("permitAll()")
    @RateLimited(value = RateLimitRule.FORGOT_PASSWORD, key = "#req.email()")
    public ApiResponse<Void> resendVerification(@Valid @RequestBody ResendVerificationRequest req) {
        signupService.resendVerification(req.email());
        return ApiResponse.success(null, MessageKey.of("success.email.sent"));
    }
}
