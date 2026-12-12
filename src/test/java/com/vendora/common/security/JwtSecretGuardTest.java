package com.vendora.common.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class JwtSecretGuardTest {

    static final String STRONG =
            Base64.getEncoder().encodeToString("a-strong-production-secret-of-40-bytes!!".getBytes());

    @Test
    void prodProfileWithDefaultSecret_failsStartup() {
        MockEnvironment env = env("prod", JwtSecretGuard.DEV_JWT_SECRET, STRONG);
        assertThatThrownBy(() -> new JwtSecretGuard(env).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET_CURRENT");
    }

    @Test
    void prodProfileWith16ByteSecret_failsStartup() {
        String short16 = Base64.getEncoder().encodeToString("only-16-bytes!!!".getBytes());
        assertThatThrownBy(() -> new JwtSecretGuard(env("prod", short16, STRONG)).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void prodProfileWithDefaultGuestSecret_failsStartup() {
        assertThatThrownBy(() ->
                        new JwtSecretGuard(env("prod", STRONG, JwtSecretGuard.DEV_GUEST_SECRET)).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("GUEST_COOKIE_SECRET");
    }

    @Test
    void sitProfileWithNonBase64Secret_failsStartup() {
        assertThatThrownBy(() -> new JwtSecretGuard(env("sit", "%%%not-base64%%%", STRONG)).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void prodProfileWithStrongSecrets_starts() {
        assertThatCode(() -> new JwtSecretGuard(env("prod", STRONG, STRONG)).afterPropertiesSet())
                .doesNotThrowAnyException();
    }

    @Test
    void devProfileWithDefaultSecret_starts() {
        MockEnvironment env = env("dev", JwtSecretGuard.DEV_JWT_SECRET, JwtSecretGuard.DEV_GUEST_SECRET);
        assertThatCode(() -> new JwtSecretGuard(env).afterPropertiesSet()).doesNotThrowAnyException();
    }

    // The relaxed profile would otherwise switch the check off and run the demo seed in production.
    @Test
    void devTogetherWithProdOrSit_failsStartup() {
        for (String real : new String[] {"prod", "sit"}) {
            MockEnvironment env = env("dev", STRONG, STRONG);
            env.addActiveProfile(real);
            assertThatThrownBy(() -> new JwtSecretGuard(env).afterPropertiesSet())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("profile");
        }
    }

    private static MockEnvironment env(String profile, String jwtSecret, String guestSecret) {
        MockEnvironment env = new MockEnvironment()
                .withProperty("vendora.security.jwt.current-secret", jwtSecret)
                .withProperty("vendora.security.guest-cookie-secret", guestSecret);
        env.setActiveProfiles(profile);
        return env;
    }
}
