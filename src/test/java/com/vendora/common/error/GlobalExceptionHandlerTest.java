package com.vendora.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class GlobalExceptionHandlerTest extends AbstractIntegrationTest {

    @Test
    void businessException_mapsStatusAndCode() {
        http.get()
                .uri("/api/v1/__test/business")
                .exchange()
                .expectStatus()
                .isEqualTo(409)
                .expectBody()
                .jsonPath("$.status")
                .isEqualTo("E")
                .jsonPath("$.errorCode")
                .isEqualTo("ER-001-012")
                .jsonPath("$.errorDesc")
                .isEqualTo("Action would leave the shop without an active ADMIN_COMPANY")
                .jsonPath("$.displayMessage")
                .isEqualTo("ร้านต้องมีผู้ดูแลอย่างน้อย 1 คน")
                .jsonPath("$.data")
                .doesNotExist();
    }

    @Test
    void businessException_formatsMessageArgs() {
        http.get()
                .uri("/api/v1/__test/locked")
                .exchange()
                .expectStatus()
                .isEqualTo(423)
                .expectBody()
                .jsonPath("$.displayMessage")
                .isEqualTo("บัญชีถูกล็อกชั่วคราว กรุณาลองใหม่ใน 12 นาที");
    }

    @Test
    void validation_returnsFieldErrors() {
        http.post()
                .uri("/api/v1/__test/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"phone\":\"12\"}")
                .exchange()
                .expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-000-001")
                .jsonPath("$.data.fieldErrors[?(@.field=='name')].message")
                .isEqualTo("กรุณากรอกข้อมูล")
                .jsonPath("$.data.fieldErrors[?(@.field=='phone')].code")
                .isEqualTo("Pattern");
    }

    @Test
    void validationFieldMessage_isLocalizedThAndEn() {
        http.post()
                .uri("/api/v1/__test/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Accept-Language", "en")
                .body("{\"name\":\"x\",\"phone\":\"12\"}")
                .exchange()
                .expectBody()
                .jsonPath("$.displayMessage")
                .isEqualTo("Please check the information you entered.")
                .jsonPath("$.data.fieldErrors[0].message")
                .isEqualTo("Phone number must start with 0 and have 9–10 digits.");
    }

    @Test
    void malformedJson_returnsMalformedRequest() {
        http.post()
                .uri("/api/v1/__test/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{")
                .exchange()
                .expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-000-002");
    }

    @Test
    void unknownPublicRoute_returnsSystem404() {
        http.get()
                .uri("/api/v1/public/nope")
                .exchange()
                .expectStatus()
                .isNotFound()
                .expectBody()
                .jsonPath("$.status")
                .isEqualTo("E")
                .jsonPath("$.errorCode")
                .isEqualTo("404");
    }

    @Test
    void dependencyDown_returnsSystem503WithRetryAfter() {
        http.get()
                .uri("/api/v1/__test/unavailable")
                .exchange()
                .expectStatus()
                .isEqualTo(503)
                .expectHeader()
                .valueEquals("Retry-After", "5")
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("503");
    }

    @Test
    void wrongMethod_returnsSystem405() {
        http.delete()
                .uri("/api/v1/__test/business")
                .exchange()
                .expectStatus()
                .isEqualTo(405)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("405");
    }

    // No body: the client just said it cannot read JSON.
    @Test
    void acceptWithoutJson_returns406() {
        http.get()
                .uri("/api/v1/public/health")
                .header("Accept", "text/csv")
                .exchange()
                .expectStatus()
                .isEqualTo(406)
                .expectBody()
                .isEmpty();
    }

    @Test
    void slugUniqueViolation_mapsToSlugTaken() {
        http.post()
                .uri("/api/v1/__test/duplicate-slug")
                .exchange()
                .expectStatus()
                .isEqualTo(409)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-002-001");
    }

    @Test
    void acceptLanguageEn_returnsEnglishDisplayMessage() {
        http.get()
                .uri("/api/v1/__test/business")
                .header("Accept-Language", "en")
                .exchange()
                .expectHeader()
                .valueEquals("Content-Language", "en")
                .expectBody()
                .jsonPath("$.displayMessage")
                .isEqualTo("A shop must have at least one administrator.");
    }

    @Test
    void unsupportedLanguage_fallsBackToThai() {
        http.get()
                .uri("/api/v1/__test/business")
                .header("Accept-Language", "ja")
                .exchange()
                .expectHeader()
                .valueEquals("Content-Language", "th")
                .expectBody()
                .jsonPath("$.displayMessage")
                .isEqualTo("ร้านต้องมีผู้ดูแลอย่างน้อย 1 คน");
    }

    @Test
    void uncaught_returns500WithRequestIdInMessage() {
        String body = http.get()
                .uri("/api/v1/__test/boom")
                .header("X-Request-Id", "req-12345678")
                .exchange()
                .expectStatus()
                .is5xxServerError()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        assertThat(body)
                .contains("\"errorCode\":\"500\"")
                .contains("req-12345678")
                .doesNotContain("IllegalStateException")
                .doesNotContain("unexpected");
    }

    @Test
    void success_usesDefaultSuccessMessage() {
        http.get()
                .uri("/api/v1/public/health")
                .exchange()
                .expectBody()
                .jsonPath("$.displayMessage")
                .isEqualTo("ดำเนินการเรียบร้อย");
    }

    @Test
    void success_withMessageKey_isLocalized() {
        http.get()
                .uri("/api/v1/__test/success-key")
                .header("Accept-Language", "en")
                .exchange()
                .expectBody()
                .jsonPath("$.displayMessage")
                .isEqualTo("Invitation sent.")
                .jsonPath("$.messageKey")
                .doesNotExist();
    }
}
