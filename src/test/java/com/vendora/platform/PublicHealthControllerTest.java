package com.vendora.platform;

import com.vendora.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;

class PublicHealthControllerTest extends AbstractIntegrationTest {

    @Test
    void health_returnsUpWrappedInApiResponse() {
        http.get()
                .uri("/api/v1/public/health")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.status")
                .isEqualTo("C")
                .jsonPath("$.errorCode")
                .isEqualTo("0000")
                .jsonPath("$.data.status")
                .isEqualTo("UP")
                .jsonPath("$.success")
                .doesNotExist();
    }
}
