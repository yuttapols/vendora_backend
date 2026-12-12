package com.vendora.common.security;

import com.vendora.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = {"springdoc.api-docs.enabled=true", "springdoc.swagger-ui.enabled=true"})
class SwaggerDocsTest extends AbstractIntegrationTest {

    @Test
    void swaggerUi_opensWithoutToken() {
        String target = http.get()
                .uri("/api/v1/docs")
                .exchange()
                .expectStatus()
                .isFound()
                .expectBody()
                .returnResult()
                .getResponseHeaders()
                .getFirst(HttpHeaders.LOCATION);
        http.get().uri(target).exchange().expectStatus().isOk();
        http.get().uri("/api/v1/docs/openapi.json").exchange().expectStatus().isOk();
    }
}
