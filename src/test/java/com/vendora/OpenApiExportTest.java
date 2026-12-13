package com.vendora;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.AbstractIntegrationTest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

// Writes target/openapi.json for the frontend API client (scripts/export-openapi.sh copies it).
@TestPropertySource(
        properties = {"vendora.cors.allowed-origins=https://app.vendora.test", "springdoc.api-docs.enabled=true"})
class OpenApiExportTest extends AbstractIntegrationTest {

    @Test
    void exportsOpenApiSpec() throws Exception {
        byte[] body = http.get()
                .uri("/api/v1/docs/openapi.json")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .returnResult()
                .getResponseBody();
        String json = new String(body, StandardCharsets.UTF_8);

        assertThat(json)
                .contains("\"openapi\"")
                .contains("/api/v1/auth/login")
                .contains("/api/v1/admin/staff")
                .contains("/api/v1/customer/shops/{slug}/login")
                .contains("/api/v1/console/companies")
                .contains("/api/v1/public/shops/{slug}")
                .contains("/api/v1/admin/catalog/categories/order")
                .contains("/api/v1/admin/catalog/products/{id}/option-groups")
                .contains("/api/v1/admin/stock/{productId}/adjust")
                .contains("/api/v1/admin/stock/movements")
                .contains("/api/v1/admin/settings/ordering")
                .contains("/api/v1/admin/catalog/products/{id}/image")
                .contains("/api/v1/public/shops/{slug}/menu");
        Path out = Path.of("target", "openapi.json");
        Files.createDirectories(out.getParent());
        Files.writeString(out, json);
        assertThat(Files.size(out)).isPositive();
    }
}
