package com.vendora.common.security;

import java.util.Base64;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

// Outside dev/test the app refuses to start with missing, short or dev-default secrets.
@Component
public class JwtSecretGuard implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(JwtSecretGuard.class);

    static final String DEV_JWT_SECRET = "ZGV2LW9ubHktand0LXNlY3JldC1jaGFuZ2UtbWUtMzItYnl0ZXMtbWlu";
    static final String DEV_GUEST_SECRET = "ZGV2LW9ubHktZ3Vlc3QtY29va2llLXNlY3JldC0zMi1ieXRlcy1taW4=";
    private static final Set<String> RELAXED_PROFILES = Set.of("dev", "test");
    private static final Set<String> DEFAULTS = Set.of(DEV_JWT_SECRET, DEV_GUEST_SECRET);
    private static final int MIN_BYTES = 32;

    private final Environment env;

    public JwtSecretGuard(Environment env) {
        this.env = env;
    }

    @Override
    public void afterPropertiesSet() {
        List<String> profiles = List.of(env.getActiveProfiles());
        if (profiles.stream().anyMatch(RELAXED_PROFILES::contains)) {
            if (profiles.contains("prod") || profiles.contains("sit")) {
                throw new IllegalStateException(
                        "Startup blocked: profile dev or test is active together with " + profiles);
            }
            return;
        }
        check("JWT_SECRET_CURRENT", env.getProperty("vendora.security.jwt.current-secret"), true);
        check("JWT_SECRET_PREVIOUS", env.getProperty("vendora.security.jwt.previous-secret"), false);
        check("GUEST_COOKIE_SECRET", env.getProperty("vendora.security.guest-cookie-secret"), true);
    }

    private void check(String name, String value, boolean required) {
        if (value == null || value.isBlank()) {
            if (required) {
                fail(name, "is empty");
            }
            return;
        }
        if (DEFAULTS.contains(value)) {
            fail(name, "uses the dev default");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException e) {
            fail(name, "is not valid base64");
            return;
        }
        if (decoded.length < MIN_BYTES) {
            fail(name, "is shorter than " + MIN_BYTES + " bytes");
        }
    }

    private static void fail(String name, String reason) {
        String message = name + " " + reason + "; set a random base64 secret of at least " + MIN_BYTES + " bytes";
        log.error("Startup blocked: {}", message);
        throw new IllegalStateException(message);
    }
}
