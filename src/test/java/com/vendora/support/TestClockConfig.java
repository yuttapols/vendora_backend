package com.vendora.support;

import java.time.Instant;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration(proxyBeanMethods = false)
public class TestClockConfig {

    public static final Instant DEFAULT_NOW = Instant.parse("2026-12-14T05:00:00Z");

    @Bean
    @Primary
    MutableClock mutableClock() {
        return new MutableClock(DEFAULT_NOW);
    }
}
