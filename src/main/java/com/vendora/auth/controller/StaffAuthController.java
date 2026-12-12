package com.vendora.auth.controller;

import com.vendora.auth.dto.AcceptInviteRequest;
import com.vendora.auth.dto.ChangePasswordRequest;
import com.vendora.auth.dto.ForgotPasswordRequest;
import com.vendora.auth.dto.LoginRequest;
import com.vendora.auth.dto.LoginResponse;
import com.vendora.auth.dto.MeResponse;
import com.vendora.auth.dto.RefreshRequest;
import com.vendora.auth.dto.ResetPasswordRequest;
import com.vendora.auth.dto.VerifyEmailRequest;
import com.vendora.auth.service.EmailVerificationService;
import com.vendora.auth.service.InviteAcceptanceService;
import com.vendora.auth.service.RefreshTokenService;
import com.vendora.auth.service.StaffAuthService;
import com.vendora.auth.service.StaffPasswordService;
import com.vendora.auth.web.AuthCookieWriter;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.web.ClientIpResolver;
import com.vendora.common.web.CookieRequestGuard;
import com.vendora.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class StaffAuthController {

    private final StaffAuthService authService;
    private final StaffPasswordService passwords;
    private final EmailVerificationService verification;
    private final InviteAcceptanceService invites;
    private final RefreshTokenService refreshTokens;
    private final AuthCookieWriter cookies;
    private final ClientIpResolver clientIp;
    private final CookieRequestGuard cookieGuard;

    public StaffAuthController(
            StaffAuthService authService,
            StaffPasswordService passwords,
            EmailVerificationService verification,
            InviteAcceptanceService invites,
            RefreshTokenService refreshTokens,
            AuthCookieWriter cookies,
            ClientIpResolver clientIp,
            CookieRequestGuard cookieGuard) {
        this.authService = authService;
        this.passwords = passwords;
        this.verification = verification;
        this.invites = invites;
        this.refreshTokens = refreshTokens;
        this.cookies = cookies;
        this.clientIp = clientIp;
        this.cookieGuard = cookieGuard;
    }

    @PostMapping("/login")
    @PreAuthorize("permitAll()")
    @RateLimited(RateLimitRule.STAFF_LOGIN)
    public ApiResponse<LoginResponse> login(
            @Valid @RequestBody LoginRequest req, HttpServletRequest request, HttpServletResponse response) {
        LoginResponse result = authService.login(req.email(), req.password(), clientIp.info(request));
        return ApiResponse.success(deliver(result, isNative(request), response), MessageKey.of("success.loggedIn"));
    }

    @PostMapping("/refresh")
    @PreAuthorize("permitAll()")
    public ApiResponse<LoginResponse> refresh(
            @Valid @RequestBody(required = false) RefreshRequest body,
            @CookieValue(name = AuthCookieWriter.REFRESH_COOKIE, required = false) String cookie,
            HttpServletRequest request,
            HttpServletResponse response) {
        String fromBody = bodyToken(body, request);
        if (fromBody == null) {
            cookieGuard.require(request);
        }
        String raw = fromBody != null ? fromBody : cookie;
        if (raw == null) {
            throw new BadCredentialsException("No refresh token");
        }
        LoginResponse result = authService.refresh(raw, clientIp.info(request));
        return ApiResponse.success(deliver(result, fromBody != null, response));
    }

    @PostMapping("/logout")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN_COMPANY','EMPLOYEE')")
    public ApiResponse<Void> logout(
            @Valid @RequestBody(required = false) RefreshRequest body,
            @CookieValue(name = AuthCookieWriter.REFRESH_COOKIE, required = false) String cookie,
            HttpServletRequest request,
            HttpServletResponse response) {
        String fromBody = bodyToken(body, request);
        authService.logout(fromBody != null ? fromBody : cookie, SecurityUtils.current());
        cookies.clear(response, PrincipalType.STAFF);
        return ApiResponse.success(null, MessageKey.of("success.loggedOut"));
    }

    @PostMapping("/change-password")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN_COMPANY','EMPLOYEE')")
    public ApiResponse<LoginResponse> changePassword(
            @Valid @RequestBody ChangePasswordRequest req, HttpServletRequest request, HttpServletResponse response) {
        LoginResponse result = passwords.change(
                SecurityUtils.current(), req.currentPassword(), req.newPassword(), clientIp.info(request));
        return ApiResponse.success(
                deliver(result, isNative(request), response), MessageKey.of("success.password.changed"));
    }

    @PostMapping("/forgot-password")
    @PreAuthorize("permitAll()")
    @RateLimited(value = RateLimitRule.FORGOT_PASSWORD, key = "#req.email()")
    public ApiResponse<Void> forgotPassword(@Valid @RequestBody ForgotPasswordRequest req) {
        passwords.forgot(req.email());
        return ApiResponse.success(null, MessageKey.of("success.email.sent"));
    }

    @PostMapping("/reset-password")
    @PreAuthorize("permitAll()")
    public ApiResponse<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest req) {
        passwords.reset(req.token(), req.newPassword());
        return ApiResponse.success(null, MessageKey.of("success.password.reset"));
    }

    @PostMapping("/verify-email")
    @PreAuthorize("permitAll()")
    public ApiResponse<LoginResponse> verifyEmail(
            @Valid @RequestBody VerifyEmailRequest req, HttpServletRequest request, HttpServletResponse response) {
        LoginResponse result = verification.verify(req.token(), clientIp.info(request));
        return ApiResponse.success(
                deliver(result, isNative(request), response), MessageKey.of("success.email.verified"));
    }

    @PostMapping("/accept-invite")
    @PreAuthorize("permitAll()")
    public ApiResponse<LoginResponse> acceptInvite(
            @Valid @RequestBody AcceptInviteRequest req, HttpServletRequest request, HttpServletResponse response) {
        LoginResponse result = invites.accept(req.token(), req.fullName(), req.password(), clientIp.info(request));
        return ApiResponse.success(
                deliver(result, isNative(request), response), MessageKey.of("success.invite.accepted"));
    }

    @GetMapping("/me")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN_COMPANY','EMPLOYEE')")
    public ApiResponse<MeResponse> me() {
        return ApiResponse.success(authService.me(SecurityUtils.current()));
    }

    // Native gets the token in the body only when it did not come from the cookie,
    // so a script on the page can never read it.
    private LoginResponse deliver(LoginResponse result, boolean inBody, HttpServletResponse response) {
        if (inBody) {
            return result;
        }
        cookies.write(response, PrincipalType.STAFF, result.refreshToken(), refreshTokens.ttl(PrincipalType.STAFF));
        return new LoginResponse(result.accessToken(), result.expiresIn(), result.user(), null);
    }

    private static String bodyToken(RefreshRequest body, HttpServletRequest request) {
        return isNative(request) && body != null ? body.refreshToken() : null;
    }

    private static boolean isNative(HttpServletRequest request) {
        return "native".equals(request.getHeader(RequestIdFilter.HEADER_CLIENT));
    }
}
