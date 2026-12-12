package com.vendora.auth.web;

import com.vendora.common.security.PrincipalType;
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
}
