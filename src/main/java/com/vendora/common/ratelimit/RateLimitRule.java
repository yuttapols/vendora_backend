package com.vendora.common.ratelimit;

import java.time.Duration;

// Limits from doc 08 §7.
public enum RateLimitRule {
    STAFF_LOGIN(10, Duration.ofMinutes(1), Scope.IP),
    CUSTOMER_AUTH(10, Duration.ofMinutes(1), Scope.IP_SLUG),
    FORGOT_PASSWORD(3, Duration.ofHours(1), Scope.EMAIL),
    SIGNUP(5, Duration.ofHours(1), Scope.IP),
    SLUG_AVAILABILITY(30, Duration.ofMinutes(1), Scope.IP),
    PUBLIC_GET(120, Duration.ofMinutes(1), Scope.IP),
    ADMIN(300, Duration.ofMinutes(1), Scope.USER),
    // Keys below are passed by the service, not read from the request.
    INVITE_PER_SHOP(20, Duration.ofHours(1), Scope.SHOP),
    INVITE_PER_EMAIL(3, Duration.ofHours(1), Scope.EMAIL),
    LOGO_UPLOAD(20, Duration.ofHours(1), Scope.SHOP),
    PRODUCT_IMAGE_UPLOAD(120, Duration.ofHours(1), Scope.SHOP);

    public enum Scope {
        IP,
        IP_SLUG,
        EMAIL,
        SHOP,
        USER
    }

    // Login rules must not open a brute-force window while Redis is down (doc 05 §7).
    public boolean failClosed() {
        return this == STAFF_LOGIN || this == CUSTOMER_AUTH;
    }

    private final int limit;
    private final Duration window;
    private final Scope scope;

    RateLimitRule(int limit, Duration window, Scope scope) {
        this.limit = limit;
        this.window = window;
        this.scope = scope;
    }

    public int limit() {
        return limit;
    }

    public Duration window() {
        return window;
    }

    public Scope scope() {
        return scope;
    }
}
