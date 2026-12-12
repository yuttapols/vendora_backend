package com.vendora.common.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

class ProductionEnvGuardTest {

    @ParameterizedTest
    @ValueSource(strings = {"dev", "sit", ""})
    void prodProfileWithOtherEnv_failsStartup(String vendoraEnv) {
        assertBlocked(env(vendoraEnv, "prod"));
    }

    @Test
    void prodProfileWithoutEnv_failsStartup() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        assertBlocked(env);
    }

    @ParameterizedTest
    @ValueSource(strings = {"dev", "sit", "test"})
    void prodEnvWithOtherProfile_failsStartup(String profile) {
        assertBlocked(env("prod", profile));
    }

    @Test
    void prodEnvWithoutProfile_failsStartup() {
        assertBlocked(env("prod"));
    }

    // A second profile would switch on what production must not have, such as the demo accounts of sit.
    @ParameterizedTest
    @ValueSource(strings = {"prod,sit", "sit,prod", "prod,other"})
    void prodTogetherWithAnotherProfile_failsStartup(String profiles) {
        assertBlocked(env("prod", profiles.split(",")));
        assertBlocked(env("sit", profiles.split(",")));
    }

    @ParameterizedTest
    @CsvSource({"prod,prod", "sit,sit", "dev,dev", "dev,test"})
    void matchingEnvAndProfile_starts(String vendoraEnv, String profile) {
        assertThatCode(() -> new ProductionEnvGuard(env(vendoraEnv, profile)).afterPropertiesSet())
                .doesNotThrowAnyException();
    }

    private static void assertBlocked(MockEnvironment env) {
        assertThatThrownBy(() -> new ProductionEnvGuard(env).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("VENDORA_ENV")
                .hasMessageContaining("profile");
    }

    private static MockEnvironment env(String vendoraEnv, String... profiles) {
        MockEnvironment env = new MockEnvironment().withProperty("vendora.images.env", vendoraEnv);
        env.setActiveProfiles(profiles);
        return env;
    }
}
