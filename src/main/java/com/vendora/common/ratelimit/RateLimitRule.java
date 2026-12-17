package com.vendora.common.ratelimit;

import java.time.Duration;

// Limits from doc 08 §7, design ITER3 §9, ITER4 §10, ITER5 §8 and ITER6 §13.
public enum RateLimitRule {
    STAFF_LOGIN(10, Duration.ofMinutes(1), Scope.IP),
    CUSTOMER_AUTH(10, Duration.ofMinutes(1), Scope.IP_SLUG),
    FORGOT_PASSWORD(3, Duration.ofHours(1), Scope.EMAIL),
    SIGNUP(5, Duration.ofHours(1), Scope.IP),
    SLUG_AVAILABILITY(30, Duration.ofMinutes(1), Scope.IP),
    // High on purpose: every customer on the shop's Wi-Fi shares one address.
    PUBLIC_GET(300, Duration.ofMinutes(1), Scope.IP),
    PUBLIC_TOKEN_GET(300, Duration.ofMinutes(1), Scope.IP),
    SSE_CONNECT(120, Duration.ofMinutes(1), Scope.IP),
    ORDER_IP_MINUTE(60, Duration.ofMinutes(1), Scope.IP_SLUG),
    ORDER_IP_HOUR(300, Duration.ofHours(1), Scope.IP_SLUG),
    ORDER_CANCEL(30, Duration.ofMinutes(1), Scope.IP_SLUG),
    SLIP_IP(60, Duration.ofHours(1), Scope.IP_SLUG),
    ADMIN(300, Duration.ofMinutes(1), Scope.USER),
    // Design ITER4 §10: every slip view downloads the file from storage.
    SLIP_VIEW(60, Duration.ofMinutes(1), Scope.USER),
    REPORT_EXPORT(10, Duration.ofMinutes(1), Scope.SHOP),
    // Design ITER6 §6.1: every page of the member list counts, so nobody pulls the whole list quickly.
    CUSTOMER_SEARCH(60, Duration.ofMinutes(1), Scope.USER),
    // Keys below are passed by the service, not read from the request.
    INVITE_PER_SHOP(20, Duration.ofHours(1), Scope.SHOP),
    INVITE_PER_EMAIL(3, Duration.ofHours(1), Scope.EMAIL),
    LOGO_UPLOAD(20, Duration.ofHours(1), Scope.SHOP),
    PRODUCT_IMAGE_UPLOAD(120, Duration.ofHours(1), Scope.SHOP),
    ORDER_ACTOR_MINUTE(5, Duration.ofMinutes(1), Scope.SERVICE),
    ORDER_ACTOR_HOUR(30, Duration.ofHours(1), Scope.SERVICE),
    ORDER_TABLE(10, Duration.ofMinutes(10), Scope.SERVICE),
    REQUEST_BILL(10, Duration.ofMinutes(10), Scope.SERVICE),
    PAYMENT_SUBMIT(5, Duration.ofMinutes(10), Scope.SERVICE),
    SLIP_UPLOAD(5, Duration.ofMinutes(10), Scope.SERVICE),
    // Design ITER6 §5.1: redeem and remove share one key (shop id and customer id), so they cannot be toggled fast.
    POINTS_REDEEM(20, Duration.ofMinutes(10), Scope.SERVICE),
    // The key is the SHA-256 of the address, never the address itself.
    ORDER_EMAIL(3, Duration.ofHours(1), Scope.SERVICE),
    // Design ITER5 §5: separate from ORDER_EMAIL so order mails do not use up the receipt quota. The key is the shop
    // id and the SHA-256 of the address, so another shop cannot use up a guest's quota (review I5-S L3).
    RECEIPT_EMAIL(5, Duration.ofHours(1), Scope.SERVICE),
    // Review I5-S L3: a shop cannot send receipt mails to any number of addresses. The key is the shop id.
    RECEIPT_EMAIL_SHOP(200, Duration.ofHours(1), Scope.SHOP);

    public enum Scope {
        IP,
        IP_SLUG,
        EMAIL,
        SHOP,
        USER,
        // Only a service knows the key (guest, table, bill); @RateLimited cannot be used.
        SERVICE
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
