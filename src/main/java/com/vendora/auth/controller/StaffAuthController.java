package com.vendora.auth.controller;

import com.vendora.auth.dto.LoginRequest;
import com.vendora.auth.dto.LoginResponse;
import com.vendora.auth.dto.MeResponse;
import com.vendora.auth.service.RefreshTokenService;
import com.vendora.auth.service.StaffAuthService;
import com.vendora.auth.web.AuthCookieWriter;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.web.ClientIpResolver;
import com.vendora.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class StaffAuthController {

    private final StaffAuthService authService;
    private final RefreshTokenService refreshTokens;
    private final AuthCookieWriter cookies;
    private final ClientIpResolver clientIp;

    public StaffAuthController(
            StaffAuthService authService,
            RefreshTokenService refreshTokens,
            AuthCookieWriter cookies,
            ClientIpResolver clientIp) {
        this.authService = authService;
        this.refreshTokens = refreshTokens;
        this.cookies = cookies;
        this.clientIp = clientIp;
    }

    @PostMapping("/login")
    @PreAuthorize("permitAll()")
    @RateLimited(RateLimitRule.STAFF_LOGIN)
    public ApiResponse<LoginResponse> login(
            @Valid @RequestBody LoginRequest req, HttpServletRequest request, HttpServletResponse response) {
        LoginResponse result = authService.login(req.email(), req.password(), clientIp.info(request));
        return ApiResponse.success(deliver(result, request, response), MessageKey.of("success.loggedIn"));
    }

    @GetMapping("/me")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN_COMPANY','EMPLOYEE')")
    public ApiResponse<MeResponse> me() {
        return ApiResponse.success(authService.me(SecurityUtils.current()));
    }

    private LoginResponse deliver(LoginResponse result, HttpServletRequest request, HttpServletResponse response) {
        cookies.write(response, PrincipalType.STAFF, result.refreshToken(), refreshTokens.ttl(PrincipalType.STAFF));
        boolean isNative = "native".equals(request.getHeader(RequestIdFilter.HEADER_CLIENT));
        return isNative ? result : new LoginResponse(result.accessToken(), result.expiresIn(), result.user(), null);
    }
}
