package com.vendora.auth.controller;

import com.vendora.auth.dto.ChangePasswordRequest;
import com.vendora.auth.dto.ChangePhoneRequest;
import com.vendora.auth.dto.CustomerLoginRequest;
import com.vendora.auth.dto.CustomerLoginResponse;
import com.vendora.auth.dto.CustomerMeDto;
import com.vendora.auth.dto.CustomerPatchRequest;
import com.vendora.auth.dto.CustomerRegisterRequest;
import com.vendora.auth.dto.ForgotPasswordRequest;
import com.vendora.auth.dto.RefreshRequest;
import com.vendora.auth.dto.ResetPasswordRequest;
import com.vendora.auth.service.CustomerAuthService;
import com.vendora.auth.service.RefreshTokenService;
import com.vendora.auth.web.AuthCookieWriter;
import com.vendora.common.i18n.SupportedLocales;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import com.vendora.common.web.ClientIpResolver;
import com.vendora.common.web.CookieRequestGuard;
import com.vendora.common.web.GuestCookieService;
import com.vendora.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// TenantFilter has already turned {slug} into the tenant and rejected tokens of other shops.
@RestController
@RequestMapping("/api/v1/customer/shops/{slug}")
public class CustomerAuthController {

    private final CustomerAuthService auth;
    private final RefreshTokenService refreshTokens;
    private final AuthCookieWriter cookies;
    private final GuestCookieService guests;
    private final ClientIpResolver clientIp;
    private final CookieRequestGuard cookieGuard;

    public CustomerAuthController(
            CustomerAuthService auth,
            RefreshTokenService refreshTokens,
            AuthCookieWriter cookies,
            GuestCookieService guests,
            ClientIpResolver clientIp,
            CookieRequestGuard cookieGuard) {
        this.auth = auth;
        this.refreshTokens = refreshTokens;
        this.cookies = cookies;
        this.guests = guests;
        this.clientIp = clientIp;
        this.cookieGuard = cookieGuard;
    }

    @PostMapping("/register")
    @PreAuthorize("permitAll()")
    @RateLimited(RateLimitRule.CUSTOMER_AUTH)
    public ApiResponse<CustomerLoginResponse> register(
            @PathVariable String slug,
            @Valid @RequestBody CustomerRegisterRequest req,
            HttpServletRequest request,
            HttpServletResponse response) {
        String locale =
                SupportedLocales.normalize(LocaleContextHolder.getLocale()).getLanguage();
        CustomerLoginResponse result =
                auth.register(TenantContext.require(), req, locale, guests.read(request), clientIp.info(request));
        return ApiResponse.success(
                deliver(slug, result, isNative(request), response), MessageKey.of("success.created"));
    }

    @PostMapping("/login")
    @PreAuthorize("permitAll()")
    @RateLimited(RateLimitRule.CUSTOMER_AUTH)
    public ApiResponse<CustomerLoginResponse> login(
            @PathVariable String slug,
            @Valid @RequestBody CustomerLoginRequest req,
            HttpServletRequest request,
            HttpServletResponse response) {
        CustomerLoginResponse result =
                auth.login(TenantContext.require(), req.identifier(), req.password(), clientIp.info(request));
        return ApiResponse.success(
                deliver(slug, result, isNative(request), response), MessageKey.of("success.loggedIn"));
    }

    @PostMapping("/refresh")
    @PreAuthorize("permitAll()")
    public ApiResponse<CustomerLoginResponse> refresh(
            @PathVariable String slug,
            @Valid @RequestBody(required = false) RefreshRequest body,
            @CookieValue(name = AuthCookieWriter.REFRESH_COOKIE, required = false) String cookie,
            HttpServletRequest request,
            HttpServletResponse response) {
        String fromBody = isNative(request) && body != null ? body.refreshToken() : null;
        if (fromBody == null) {
            cookieGuard.require(request);
        }
        String raw = fromBody != null ? fromBody : cookie;
        if (raw == null) {
            throw new BadCredentialsException("No refresh token");
        }
        return ApiResponse.success(
                deliver(slug, auth.refresh(raw, clientIp.info(request)), fromBody != null, response));
    }

    @PostMapping("/logout")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ApiResponse<Void> logout(
            @PathVariable String slug,
            @Valid @RequestBody(required = false) RefreshRequest body,
            @CookieValue(name = AuthCookieWriter.REFRESH_COOKIE, required = false) String cookie,
            HttpServletRequest request,
            HttpServletResponse response) {
        String fromBody = isNative(request) && body != null ? body.refreshToken() : null;
        auth.logout(fromBody != null ? fromBody : cookie, SecurityUtils.current());
        cookies.clearCustomer(response, slug);
        return ApiResponse.success(null, MessageKey.of("success.loggedOut"));
    }

    @PostMapping("/forgot-password")
    @PreAuthorize("permitAll()")
    @RateLimited(value = RateLimitRule.FORGOT_PASSWORD, key = "#req.email()")
    public ApiResponse<Void> forgotPassword(@PathVariable String slug, @Valid @RequestBody ForgotPasswordRequest req) {
        auth.forgot(TenantContext.require(), req.email());
        return ApiResponse.success(null, MessageKey.of("success.email.sent"));
    }

    @PostMapping("/reset-password")
    @PreAuthorize("permitAll()")
    public ApiResponse<Void> resetPassword(@PathVariable String slug, @Valid @RequestBody ResetPasswordRequest req) {
        auth.reset(TenantContext.require(), req.token(), req.newPassword());
        return ApiResponse.success(null, MessageKey.of("success.password.reset"));
    }

    @GetMapping("/me")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ApiResponse<CustomerMeDto> me(@PathVariable String slug) {
        return ApiResponse.success(auth.me(SecurityUtils.current()));
    }

    @PatchMapping("/me")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ApiResponse<CustomerMeDto> updateMe(
            @PathVariable String slug, @Valid @RequestBody CustomerPatchRequest req) {
        return ApiResponse.success(
                auth.updateMe(SecurityUtils.current(), req.displayName(), req.locale()),
                MessageKey.of("success.saved"));
    }

    // The limit also keeps a member from testing which phones are registered.
    @PutMapping("/me/phone")
    @PreAuthorize("hasRole('CUSTOMER')")
    @RateLimited(RateLimitRule.CUSTOMER_AUTH)
    public ApiResponse<CustomerMeDto> changePhone(
            @PathVariable String slug, @Valid @RequestBody ChangePhoneRequest req, HttpServletRequest request) {
        return ApiResponse.success(
                auth.changePhone(SecurityUtils.current(), req.phone(), req.currentPassword(), clientIp.info(request)),
                MessageKey.of("success.saved"));
    }

    // Every other session ends; this device gets a new one, like a login.
    @PostMapping("/me/password")
    @PreAuthorize("hasRole('CUSTOMER')")
    @RateLimited(RateLimitRule.CUSTOMER_AUTH)
    public ApiResponse<CustomerLoginResponse> changePassword(
            @PathVariable String slug,
            @Valid @RequestBody ChangePasswordRequest req,
            HttpServletRequest request,
            HttpServletResponse response) {
        CustomerLoginResponse result = auth.changePassword(
                SecurityUtils.current(), req.currentPassword(), req.newPassword(), clientIp.info(request));
        return ApiResponse.success(
                deliver(slug, result, isNative(request), response), MessageKey.of("success.password.changed"));
    }

    private CustomerLoginResponse deliver(
            String slug, CustomerLoginResponse result, boolean inBody, HttpServletResponse response) {
        if (inBody) {
            return result;
        }
        cookies.writeCustomer(response, slug, result.refreshToken(), refreshTokens.ttl(PrincipalType.CUSTOMER));
        return result.withoutRefreshToken();
    }

    private static boolean isNative(HttpServletRequest request) {
        return "native".equals(request.getHeader(RequestIdFilter.HEADER_CLIENT));
    }
}
