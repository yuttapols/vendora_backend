package com.vendora.company;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.AuthHelper;
import com.vendora.support.TestDataFactory;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.client.RestTestClient;

class PublicShopTest extends AbstractIntegrationTest {

    @Autowired
    AuthHelper auth;

    long shop;

    @BeforeEach
    void data() {
        clock.setInstant(Instant.parse("2026-12-14T05:00:00Z"));
        shop = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        TestDataFactory.shopDefaults(jdbc, shop);
    }

    @Test
    void publishedShop_returnsProfileThemeHoursAndOpenState() {
        Map<String, Object> data = data(get("SHOP-A"));
        assertThat(data)
                .containsEntry("slug", "shop-a")
                .containsEntry("name", "Shop shop-a")
                .containsEntry("shopType", "RETAIL_QUEUE")
                .containsEntry("theme", Map.of("preset", "vendora"))
                .containsEntry("timezone", "Asia/Bangkok")
                .containsEntry("isOpenNow", true)
                .containsEntry("paymentMethods", List.of("CASH"))
                .containsEntry("capabilities", List.of("QUEUE_ORDERING", "STOCK"))
                .doesNotContainKeys("closedReason", "id", "companyId", "openNow");
        assertThat((List<?>) data.get("hours")).hasSize(7);
    }

    @Test
    void BR_C5_temporarilyClosed_reportsReason() {
        jdbc.sql("UPDATE companies SET is_temporarily_closed = TRUE").update();
        assertThat(data(get("shop-a")))
                .containsEntry("isOpenNow", false)
                .containsEntry("closedReason", "TEMPORARILY_CLOSED");
    }

    @Test
    void BR_C5_outsideHours_reportsReason() {
        clock.setInstant(Instant.parse("2026-12-14T14:00:00Z"));
        assertThat(data(get("shop-a")))
                .containsEntry("isOpenNow", false)
                .containsEntry("closedReason", "OUTSIDE_HOURS");
    }

    @Test
    void BR_C6_suspendedShop_returnsClosedReasonSuspendedWithoutDetails() {
        jdbc.sql("UPDATE companies SET status = 'SUSPENDED', suspended_reason = 'unpaid'")
                .update();
        Map<String, Object> data = data(get("shop-a"));
        assertThat(data)
                .containsEntry("isOpenNow", false)
                .containsEntry("closedReason", "SUSPENDED")
                .doesNotContainKeys("hours", "paymentMethods");
        assertThat(data.toString()).doesNotContain("unpaid");
    }

    @Test
    void unpublishedShop_returns404NotPublished() {
        jdbc.sql("UPDATE companies SET is_published = FALSE").update();
        expectError(get("shop-a"), 404, "ER-002-005");
        jdbc.sql("UPDATE companies SET is_published = TRUE, status = 'PENDING_VERIFICATION'")
                .update();
        expectError(get("shop-a"), 404, "ER-002-005");
        jdbc.sql("UPDATE companies SET is_published = FALSE, status = 'SUSPENDED'")
                .update();
        expectError(get("shop-a"), 404, "ER-002-005");
    }

    @Test
    void unknownSlug_notFound() {
        get("nope-shop").expectStatus().isNotFound();
        get("a_b").expectStatus().isNotFound();
    }

    @Test
    void response_neverContainsBankAccountOrPromptPayId() {
        jdbc.sql("""
                        UPDATE company_payment_settings SET promptpay_enabled = TRUE, promptpay_id = '0812345678',
                            promptpay_account_name = 'SECRETNAME', bank_transfer_enabled = TRUE, bank_name = 'KBANK',
                            bank_account_name = 'SECRETNAME', bank_account_no = '9876543210'
                        """).update();
        String body = get("shop-a")
                .expectStatus()
                .isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        assertThat(body)
                .contains("PROMPTPAY", "BANK_TRANSFER")
                .doesNotContain("0812345678", "9876543210", "SECRETNAME");
    }

    @Test
    void firstVisit_setsSignedGuestCookie_tamperedCookieReplaced() {
        String setCookie = cookie(get("shop-a"));
        assertThat(setCookie).startsWith("vg=").contains("HttpOnly", "Secure", "SameSite=Lax", "Max-Age=7776000");
        String value = setCookie.substring(3, setCookie.indexOf(';'));
        assertThat(cookie(getWithCookie(value))).as("valid cookie is kept").isNull();
        String tampered = (value.charAt(0) == 'a' ? 'b' : 'a') + value.substring(1);
        assertThat(cookie(getWithCookie(tampered))).startsWith("vg=");
        assertThat(cookie(getWithCookie("garbage"))).startsWith("vg=");
    }

    @Test
    void slugChange_oldSlugReturns404AfterEvict() {
        get("shop-a").expectStatus().isOk();
        String owner = auth.staffToken(TestDataFactory.staff(jdbc, shop, "owner@a.test", "ADMIN_COMPANY"));
        http.put()
                .uri("/api/v1/admin/settings/profile")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner)
                .body(Map.of("name", "A", "defaultLocale", "th", "slug", "shop-new"))
                .exchange()
                .expectStatus()
                .isOk();
        get("shop-a").expectStatus().isNotFound();
        get("shop-new").expectStatus().isOk();
    }

    @Test
    void slugLookup_isCached() {
        get("shop-a").expectStatus().isOk();
        assertThat(redis.opsForValue().get("slug:shop-a")).isEqualTo(String.valueOf(shop));
    }

    @Test
    void tooManyRequests_rateLimited() {
        for (int i = 0; i < 120; i++) {
            get("shop-a").expectStatus().isOk();
        }
        get("shop-a").expectStatus().isEqualTo(429);
    }

    private RestTestClient.ResponseSpec get(String slug) {
        return http.get().uri("/api/v1/public/shops/{slug}", slug).exchange();
    }

    private RestTestClient.ResponseSpec getWithCookie(String value) {
        return http.get()
                .uri("/api/v1/public/shops/shop-a")
                .header(HttpHeaders.COOKIE, "vg=" + value)
                .exchange();
    }

    private static String cookie(RestTestClient.ResponseSpec response) {
        return response.expectStatus()
                .isOk()
                .expectBody()
                .returnResult()
                .getResponseHeaders()
                .getFirst(HttpHeaders.SET_COOKIE);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> data(RestTestClient.ResponseSpec response) {
        return (Map<String, Object>) response.expectStatus()
                .isOk()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody()
                .get("data");
    }

    private static void expectError(RestTestClient.ResponseSpec response, int status, String code) {
        response.expectStatus()
                .isEqualTo(status)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo(code);
    }
}
