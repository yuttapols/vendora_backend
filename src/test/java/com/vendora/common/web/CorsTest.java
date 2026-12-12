package com.vendora.common.web;

import com.vendora.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;

// Frontend hosted on another origin (e.g. Cloudflare Pages on app.{domain}) calling the API with cookies.
@TestPropertySource(
        properties = {"vendora.cors.allowed-origins=https://app.vendora.test", "springdoc.api-docs.enabled=true"})
class CorsTest extends AbstractIntegrationTest {

    @Test
    void preflight_fromConfiguredOrigin_allowsCredentialsAndApiHeaders() {
        http.options()
                .uri("/api/v1/auth/refresh")
                .header(HttpHeaders.ORIGIN, "https://app.vendora.test")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .header(
                        HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS,
                        "authorization,content-type,x-requested-with,x-client")
                .exchange()
                .expectStatus()
                .isOk()
                .expectHeader()
                .valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://app.vendora.test")
                .expectHeader()
                .valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true");
    }

    @Test
    void actualRequest_exposesRequestId() {
        http.get()
                .uri("/api/v1/public/health")
                .header(HttpHeaders.ORIGIN, "https://app.vendora.test")
                .exchange()
                .expectHeader()
                .valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://app.vendora.test")
                .expectHeader()
                .value(
                        HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                        v -> org.assertj.core.api.Assertions.assertThat(v).containsIgnoringCase("X-Request-Id"));
    }

    @Test
    void preflight_fromOtherOrigin_isRejected() {
        http.options()
                .uri("/api/v1/auth/refresh")
                .header(HttpHeaders.ORIGIN, "https://evil.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .exchange()
                .expectStatus()
                .isForbidden()
                .expectHeader()
                .doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }
}
