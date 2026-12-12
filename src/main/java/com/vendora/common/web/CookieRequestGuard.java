package com.vendora.common.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.springframework.core.env.Environment;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

// CSRF check for cookie-based endpoints (refresh/logout): known origin + custom header.
@Component
public class CookieRequestGuard {

    private static final String REQUESTED_WITH = "vendora";

    private final Set<String> allowedOrigins = new HashSet<>();

    public CookieRequestGuard(Environment env) {
        allowedOrigins.add("https://" + env.getRequiredProperty("vendora.base-domain"));
        allowedOrigins.addAll(CorsConfig.allowedOrigins(env));
        if (Arrays.asList(env.getActiveProfiles()).contains("dev")) {
            allowedOrigins.add("http://localhost:5173");
            allowedOrigins.add("http://localhost:3000");
        }
    }

    public void require(HttpServletRequest request) {
        String origin = request.getHeader("Origin");
        if (origin == null || !allowedOrigins.contains(origin)) {
            throw new AccessDeniedException("Origin not allowed");
        }
        if (!REQUESTED_WITH.equals(request.getHeader("X-Requested-With"))) {
            throw new AccessDeniedException("Missing X-Requested-With");
        }
    }
}
