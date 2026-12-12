package com.vendora.auth.web;

import com.vendora.common.security.PrincipalType;
import com.vendora.common.tenant.SlugPolicy;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

@Component
public class AuthCookieWriter {

    public static final String REFRESH_COOKIE = "rt";

    public void write(HttpServletResponse response, PrincipalType type, String rawToken, Duration maxAge) {
        response.addHeader(
                HttpHeaders.SET_COOKIE,
                ResponseCookie.from(REFRESH_COOKIE, rawToken)
                        .httpOnly(true)
                        .secure(true)
                        .sameSite("Strict")
                        .path(type == PrincipalType.STAFF ? "/api/v1/auth" : "/api/v1/customer")
                        .maxAge(maxAge)
                        .build()
                        .toString());
    }

    public void clear(HttpServletResponse response, PrincipalType type) {
        write(response, type, "", Duration.ZERO);
    }

    // Scoped to one shop: a member of several shops keeps a separate session per shop.
    public void writeCustomer(HttpServletResponse response, String slug, String rawToken, Duration maxAge) {
        response.addHeader(
                HttpHeaders.SET_COOKIE,
                ResponseCookie.from(REFRESH_COOKIE, rawToken)
                        .httpOnly(true)
                        .secure(true)
                        .sameSite("Strict")
                        .path(customerPath(slug))
                        .maxAge(maxAge)
                        .build()
                        .toString());
    }

    public void clearCustomer(HttpServletResponse response, String slug) {
        writeCustomer(response, slug, "", Duration.ZERO);
    }

    private static String customerPath(String slug) {
        return "/api/v1/customer/shops/" + SlugPolicy.normalize(slug);
    }
}
