package com.vendora.support;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

// Leaves the VDR-103 test endpoints open; the real chain still guards everything else.
@Configuration(proxyBeanMethods = false)
public class TestSecurityConfig {

    @Bean
    @Order(0)
    SecurityFilterChain testEndpointsChain(HttpSecurity http) throws Exception {
        return http.securityMatcher("/api/v1/__test/**")
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
    }
}
