package com.vendora.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration(proxyBeanMethods = false)
public class TestImageStorageConfig {

    @Bean
    @Primary
    FakeImageStorage fakeImageStorage() {
        FakeImageStorage storage = new FakeImageStorage();
        storage.reset();
        return storage;
    }
}
