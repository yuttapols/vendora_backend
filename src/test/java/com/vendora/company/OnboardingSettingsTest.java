package com.vendora.company;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.AuthHelper;
import com.vendora.support.TestDataFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.client.RestTestClient;

class OnboardingSettingsTest extends AbstractIntegrationTest {

    @Autowired
    AuthHelper auth;

    long shop;
    String owner;
    String employee;

    @BeforeEach
    void data() {
        shop = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        TestDataFactory.shopDefaults(jdbc, shop);
        jdbc.sql("UPDATE companies SET is_published = FALSE").update();
        owner = auth.staffToken(TestDataFactory.staff(jdbc, shop, "owner@a.test", "ADMIN_COMPANY"));
        employee = auth.staffToken(TestDataFactory.staff(jdbc, shop, "emp@a.test", "EMPLOYEE"));
    }

    @Test
    void onboardingStatus_reflectsDefaultsAfterSignup() {
        assertThat(data(get(owner, "/onboarding")))
                .isEqualTo(Map.of(
                        "profileDone", false,
                        "logoDone", false,
                        "hoursDone", true,
                        "paymentDone", true,
                        "themeDone", true,
                        "published", false));
        put(owner, "/settings/profile", profile("shop-a")).expectStatus().isOk();
        assertThat(data(get(owner, "/onboarding"))).containsEntry("profileDone", true);
    }

    @Test
    void BR_C7_paymentValidation_and_publishRequirements() {
        var promptpay = payment(false);
        promptpay.put("promptpayEnabled", true);
        expectFieldErrors(put(owner, "/settings/payment", promptpay), "promptpayId");
        promptpay.put("promptpayId", "12345");
        expectFieldErrors(put(owner, "/settings/payment", promptpay), "promptpayId");

        var bank = payment(false);
        bank.put("bankTransferEnabled", true);
        expectFieldErrors(put(owner, "/settings/payment", bank), "bankName", "bankAccountName", "bankAccountNo");

        put(owner, "/settings/payment", payment(false)).expectStatus().isOk();
        expectError(call(HttpMethod.POST, owner, "/onboarding/publish", null), 409, "ER-002-007");
        assertThat(count("companies WHERE is_published")).isZero();
    }

    @Test
    void BR_C7_publishedShop_cannotDisableEveryMethod() {
        call(HttpMethod.POST, owner, "/onboarding/publish", null).expectStatus().isOk();
        expectError(put(owner, "/settings/payment", payment(false)), 409, "ER-002-007");
        assertThat(count("company_payment_settings WHERE cash_enabled")).isEqualTo(1);
    }

    @Test
    void payment_savedAndReadBack() {
        var body = payment(true);
        body.put("promptpayEnabled", true);
        body.put("promptpayId", "0812345678");
        body.put("promptpayAccountName", "Somchai");
        put(owner, "/settings/payment", body).expectStatus().isOk();
        assertThat(data(get(owner, "/settings/payment")))
                .containsEntry("promptpayId", "0812345678")
                .containsEntry("cashEnabled", true)
                .containsEntry("bankTransferEnabled", false);
        String detail = jdbc.sql("SELECT detail::text FROM audit_logs WHERE action = 'SETTINGS_UPDATED'")
                .query(String.class)
                .single();
        assertThat(detail).contains("payment", "promptpayId").doesNotContain("0812345678");
    }

    @Test
    void publish_setsPublishedAndOnboardingCompleted() {
        call(HttpMethod.POST, owner, "/onboarding/publish", null).expectStatus().isOk();
        assertThat(count("companies WHERE is_published AND onboarding_completed_at IS NOT NULL"))
                .isEqualTo(1);
        call(HttpMethod.POST, owner, "/onboarding/publish", null).expectStatus().isOk();
        assertThat(count("audit_logs WHERE action = 'SHOP_PUBLISHED'")).isEqualTo(1);
    }

    @Test
    void BR_C2_secondSlugChangeWithin30Days_rejected() {
        put(owner, "/settings/profile", profile(" Shop-New ")).expectStatus().isOk();
        assertThat(data(get(owner, "/settings/profile"))).containsEntry("slug", "shop-new");
        clock.advance(Duration.ofDays(29));
        refreshTokens();
        expectError(put(owner, "/settings/profile", profile("shop-newer")), 409, "ER-002-003");
        put(owner, "/settings/profile", profile("shop-new")).expectStatus().isOk();
        clock.advance(Duration.ofDays(2));
        refreshTokens();
        put(owner, "/settings/profile", profile("shop-newer")).expectStatus().isOk();
    }

    @Test
    void profile_slugTakenOrReserved_rejected() {
        TestDataFactory.company(jdbc, "shop-b", "RETAIL_QUEUE");
        expectError(put(owner, "/settings/profile", profile("SHOP-B")), 409, "ER-002-001");
        expectError(put(owner, "/settings/profile", profile("admin")), 400, "ER-002-002");
    }

    @Test
    void profile_invalidFields_rejected_andBlankOptionalCleared() {
        var body = profile("shop-a");
        body.put("phone", "123");
        body.put("taxId", "12");
        body.put("defaultLocale", "fr");
        body.put("name", " ");
        expectFieldErrors(put(owner, "/settings/profile", body), "phone", "taxId", "defaultLocale", "name");
        body = profile("shop-a");
        body.put("nameEn", "  ");
        body.put("taxId", "");
        put(owner, "/settings/profile", body).expectStatus().isOk();
        assertThat(data(get(owner, "/settings/profile"))).doesNotContainKeys("nameEn", "taxId");
    }

    @Test
    void unchangedSettings_writeNoAudit() {
        put(owner, "/settings/profile", profile("shop-a")).expectStatus().isOk();
        put(owner, "/settings/profile", profile("shop-a")).expectStatus().isOk();
        assertThat(count("audit_logs")).isEqualTo(1);
    }

    @Test
    void businessHours_requiresSevenDistinctDays() {
        var six = week();
        six.removeLast();
        expectFieldErrors(put(owner, "/settings/business-hours", six), "days");
        var duplicate = week();
        duplicate.set(6, day(1, "10:00", "20:00"));
        expectFieldErrors(put(owner, "/settings/business-hours", duplicate), "days");
    }

    @Test
    void businessHours_openWithoutTimesOrSameTimes_rejected() {
        var days = week();
        days.set(0, new HashMap<>(Map.of("dayOfWeek", 1, "closed", false)));
        days.set(1, day(2, "09:00", "09:00"));
        expectFieldErrors(
                put(owner, "/settings/business-hours", days), "days[0].open", "days[0].close", "days[1].close");
    }

    @Test
    void businessHours_pastMidnightAndClosedDay_saved() {
        var days = week();
        days.set(4, day(5, "17:00", "02:00"));
        days.set(6, new HashMap<>(Map.of("dayOfWeek", 7, "closed", true)));
        put(owner, "/settings/business-hours", days).expectStatus().isOk();
        assertThat(count("business_hours WHERE day_of_week = 5 AND close_time = '02:00'"))
                .isEqualTo(1);
        assertThat(count("business_hours WHERE day_of_week = 7 AND is_closed")).isEqualTo(1);
        get(owner, "/settings/business-hours")
                .expectBody()
                .jsonPath("$.data.length()")
                .isEqualTo(7)
                .jsonPath("$.data[4].open")
                .isEqualTo("17:00")
                .jsonPath("$.data[6].closed")
                .isEqualTo(true);
    }

    @Test
    void theme_savedAndReset() {
        put(owner, "/settings/theme", Map.of("preset", "ocean", "primaryHex", "#12abEF"))
                .expectStatus()
                .isOk();
        assertThat(data(get(owner, "/settings/theme"))).isEqualTo(Map.of("preset", "ocean", "primaryHex", "#12abEF"));
        put(owner, "/settings/theme", Map.of("preset", "plum")).expectStatus().isOk();
        assertThat(data(get(owner, "/settings/theme"))).isEqualTo(Map.of("preset", "plum"));
    }

    @Test
    void theme_invalidHex_validationError() {
        expectFieldErrors(
                put(owner, "/settings/theme", Map.of("preset", "neon", "primaryHex", "red")), "preset", "primaryHex");
    }

    @Test
    void employee_canToggleOpenStateButNotProfile() {
        put(employee, "/settings/open-state", Map.of("temporarilyClosed", true))
                .expectStatus()
                .isOk();
        assertThat(count("companies WHERE is_temporarily_closed")).isEqualTo(1);
        expectFieldErrors(put(employee, "/settings/open-state", Map.of()), "temporarilyClosed");
        for (String path : List.of(
                "/onboarding",
                "/settings/profile",
                "/settings/business-hours",
                "/settings/payment",
                "/settings/theme")) {
            get(employee, path).expectStatus().isForbidden();
        }
        put(employee, "/settings/profile", profile("shop-a")).expectStatus().isForbidden();
        call(HttpMethod.POST, employee, "/onboarding/publish", null)
                .expectStatus()
                .isForbidden();
    }

    private void refreshTokens() {
        owner = auth.staffToken(1);
    }

    private static Map<String, Object> profile(String slug) {
        return new HashMap<>(Map.of(
                "name", "ร้านกาแฟ",
                "nameEn", "Coffee",
                "phone", "0812345678",
                "address", "Bangkok",
                "taxId", "1234567890123",
                "defaultLocale", "th",
                "slug", slug));
    }

    private static Map<String, Object> payment(boolean cash) {
        return new HashMap<>(Map.of(
                "cashEnabled", cash,
                "promptpayEnabled", false,
                "bankTransferEnabled", false,
                "slipUploadEnabled", true));
    }

    private static List<Map<String, Object>> week() {
        List<Map<String, Object>> days = new ArrayList<>();
        for (int d = 1; d <= 7; d++) {
            days.add(day(d, "10:00", "20:00"));
        }
        return days;
    }

    private static Map<String, Object> day(int dayOfWeek, String open, String close) {
        return new HashMap<>(Map.of("dayOfWeek", dayOfWeek, "closed", false, "open", open, "close", close));
    }

    private RestTestClient.ResponseSpec get(String token, String path) {
        return call(HttpMethod.GET, token, path, null);
    }

    private RestTestClient.ResponseSpec put(String token, String path, Object body) {
        return call(HttpMethod.PUT, token, path, body);
    }

    private RestTestClient.ResponseSpec call(HttpMethod method, String token, String path, Object body) {
        var request =
                http.method(method).uri("/api/v1/admin" + path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        return body == null ? request.exchange() : request.body(body).exchange();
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

    private long count(String fromWhere) {
        return jdbc.sql("SELECT count(*) FROM " + fromWhere).query(Long.class).single();
    }

    private static void expectFieldErrors(RestTestClient.ResponseSpec response, String... fields) {
        Map<?, ?> body = response.expectStatus()
                .isBadRequest()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody();
        assertThat(body.get("errorCode")).isEqualTo("ER-000-001");
        List<?> errors = (List<?>) ((Map<?, ?>) body.get("data")).get("fieldErrors");
        assertThat(errors.stream()
                        .map(e -> String.valueOf(((Map<?, ?>) e).get("field")))
                        .distinct()
                        .toList())
                .containsExactlyInAnyOrder(fields);
        assertThat(errors)
                .allSatisfy(e -> assertThat((String) ((Map<?, ?>) e).get("message"))
                        .isNotBlank()
                        .doesNotContain("validation.", "{"));
    }

    private static void expectError(RestTestClient.ResponseSpec response, int status, String code) {
        response.expectStatus()
                .isEqualTo(status)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo(code);
    }
}
