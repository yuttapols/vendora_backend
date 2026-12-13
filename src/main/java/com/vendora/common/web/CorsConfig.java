package com.vendora.common.web;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

// Empty CORS_ALLOWED_ORIGINS = same-origin deploy (Caddy serves frontend and /api together): no CORS headers.
@Configuration
public class CorsConfig {

    static List<String> allowedOrigins(Environment env) {
        return Arrays.stream(env.getProperty("vendora.cors.allowed-origins", "").split(","))
                .map(String::strip)
                .filter(o -> !o.isEmpty())
                .toList();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(Environment env) {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        List<String> origins = allowedOrigins(env);
        if (origins.isEmpty()) {
            return source;
        }
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        config.setAllowedHeaders(List.of(
                HttpHeaders.AUTHORIZATION,
                HttpHeaders.CONTENT_TYPE,
                HttpHeaders.ACCEPT,
                HttpHeaders.ACCEPT_LANGUAGE,
                "X-Requested-With",
                "Idempotency-Key",
                "X-Client",
                "X-Client-Version",
                RequestIdFilter.HEADER_REQUEST_ID));
        config.setExposedHeaders(List.of(
                RequestIdFilter.HEADER_REQUEST_ID,
                HttpHeaders.CONTENT_LANGUAGE,
                HttpHeaders.RETRY_AFTER,
                // CSV exports name their file (design ITER4 §6).
                HttpHeaders.CONTENT_DISPOSITION));
        config.setAllowCredentials(true);
        config.setMaxAge(Duration.ofHours(1));
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
