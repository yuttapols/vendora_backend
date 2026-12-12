package com.vendora.common.web;

import com.vendora.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;

class RequestIdFilterTest extends AbstractIntegrationTest {

    @Test
    void requestIdFromHeaderIsEchoed() {
        http.get()
                .uri("/api/v1/public/health")
                .header("X-Request-Id", "abc-12345678")
                .exchange()
                .expectHeader()
                .valueEquals("X-Request-Id", "abc-12345678")
                .expectBody()
                .jsonPath("$.requestId")
                .isEqualTo("abc-12345678");
    }

    @Test
    void invalidRequestIdIsReplaced() {
        http.get()
                .uri("/api/v1/public/health")
                .header("X-Request-Id", "bad id <script>")
                .exchange()
                .expectHeader()
                .value(
                        "X-Request-Id",
                        v -> org.assertj.core.api.Assertions.assertThat(v).matches("^[0-9A-Za-z-]{8,64}$"));
    }

    @Test
    void clientHeadersAppearInMdc() {
        http.get()
                .uri("/api/v1/__test/mdc")
                .header("X-Client", "backoffice")
                .header("X-Client-Version", "0.1.0")
                .exchange()
                .expectBody()
                .jsonPath("$.data.client")
                .isEqualTo("backoffice")
                .jsonPath("$.data.clientVersion")
                .isEqualTo("0.1.0");
    }

    @Test
    void unknownClientIsNormalized() {
        http.get()
                .uri("/api/v1/__test/mdc")
                .header("X-Client", "curl/8")
                .exchange()
                .expectBody()
                .jsonPath("$.data.client")
                .isEqualTo("unknown");
    }
}
