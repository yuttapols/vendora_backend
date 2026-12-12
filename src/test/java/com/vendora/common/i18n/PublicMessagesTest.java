package com.vendora.common.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;

class PublicMessagesTest extends AbstractIntegrationTest {

    @Test
    void returnsLocaleMapWithEtag_and304OnMatch() {
        String etag = http.get()
                .uri("/api/v1/public/messages?locale=en")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.data.messages['validation.required']")
                .isEqualTo("This field is required.")
                .jsonPath("$.data.version")
                .isNumber()
                .returnResult()
                .getResponseHeaders()
                .getETag();
        assertThat(etag).isNotBlank();

        http.get()
                .uri("/api/v1/public/messages?locale=en")
                .header("If-None-Match", etag)
                .exchange()
                .expectStatus()
                .isNotModified();
    }

    @Test
    void localeFromAcceptLanguageWhenParamMissing() {
        http.get()
                .uri("/api/v1/public/messages")
                .header("Accept-Language", "th")
                .exchange()
                .expectBody()
                .jsonPath("$.data.messages['success.saved']")
                .isEqualTo("บันทึกข้อมูลเรียบร้อย");
    }

    @Test
    void emailCategoryNotExposed() {
        http.get()
                .uri("/api/v1/public/messages?locale=th")
                .exchange()
                .expectBody()
                .jsonPath("$.data.messages['email.invite.subject']")
                .doesNotExist()
                .jsonPath("$.data.messages['error.LAST_ADMIN']")
                .exists()
                .jsonPath("$.data.messages['warning.unsavedChanges']")
                .exists();
    }
}
