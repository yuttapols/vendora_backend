package com.vendora.common.security;

import java.time.Duration;

public enum ActionPurpose {
    VERIFY_EMAIL(Duration.ofHours(24)),
    INVITE(Duration.ofHours(72)),
    RESET_PASSWORD(Duration.ofMinutes(30));

    private final Duration ttl;

    ActionPurpose(Duration ttl) {
        this.ttl = ttl;
    }

    public Duration ttl() {
        return ttl;
    }
}
