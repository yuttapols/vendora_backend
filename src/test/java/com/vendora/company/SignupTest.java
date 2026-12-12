package com.vendora.company;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.common.notification.OutboxWorker;
import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.CapturingEmailSender;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.client.RestTestClient;

class SignupTest extends AbstractIntegrationTest {

    static final String PASSWORD = "Coffee2026x";
    static final Pattern TOKEN = Pattern.compile("verify-email\\?token=([A-Za-z0-9_-]+)");

    @Autowired
    OutboxWorker outbox;

    @Autowired
    CapturingEmailSender mail;

    @BeforeEach
    void clearMail() {
        mail.reset();
    }

    @Test
    void BR_C10_signupRetail_createsDefaults() {
        signup(request("my-shop", "owner@a.test"))
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.data.slug")
                .isEqualTo("my-shop")
                .jsonPath("$.data.companyId")
                .isNumber();
        Map<String, Object> company = jdbc.sql("""
                        SELECT theme_preset, default_locale, status, is_published, shop_type FROM companies
                        """).query().singleRow();
        assertThat(company)
                .containsEntry("theme_preset", "vendora")
                .containsEntry("default_locale", "en")
                .containsEntry("status", "PENDING_VERIFICATION")
                .containsEntry("is_published", false)
                .containsEntry("shop_type", "RETAIL_QUEUE");
        assertThat(count("company_payment_settings WHERE cash_enabled AND NOT promptpay_enabled"))
                .isEqualTo(1);
        assertThat(count("business_hours WHERE open_time = '10:00' AND close_time = '20:00' AND NOT is_closed"))
                .isEqualTo(7);
        assertThat(count("users WHERE role = 'ADMIN_COMPANY' AND status = 'ACTIVE' AND email_verified_at IS NULL"))
                .isEqualTo(1);
        assertThat(count("audit_logs WHERE action = 'COMPANY_CREATED'")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT password_hash FROM users")
                        .query(String.class)
                        .single())
                .doesNotContain(PASSWORD);
        assertThat(outbox.runOnce()).isEqualTo(1);
        assertThat(mail.sent()).extracting(CapturingEmailSender.Sent::to).containsExactly("owner@a.test");
    }

    @Test
    void nonAsciiEmail_isRejected() {
        signup(request("my-shop", "v\u0131ctim@gma\u0131l.com"))
                .expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.data.fieldErrors[0].field")
                .isEqualTo("email");
        assertThat(count("users")).isZero();
    }

    @Test
    void BR_C10_signupDineIn_defaultsThemeSunset() {
        var body = request("my-shop", "owner@a.test");
        body.put("shopType", "DINE_IN_TABLE");
        signup(body).expectStatus().isOk();
        assertThat(count("companies WHERE theme_preset = 'sunset'")).isEqualTo(1);
    }

    @Test
    void slugAvailability_reportsTakenReservedInvalid() {
        signup(request("my-shop", "owner@a.test")).expectStatus().isOk();
        expectAvailability(" My-Shop ", false, "TAKEN", "my-shop");
        expectAvailability("admin", false, "RESERVED", "admin");
        expectAvailability("a_b", false, "INVALID_FORMAT", "a_b");
        expectAvailability("other-shop", true, null, "other-shop");
    }

    @Test
    void signup_duplicateSlugDifferentCase_slugTaken() {
        signup(request("my-shop", "owner@a.test")).expectStatus().isOk();
        expectError(signup(request("MY-SHOP", "other@a.test")), 409, "ER-002-001");
    }

    @Test
    void signup_reservedSlug_rejected() {
        expectError(signup(request("console", "owner@a.test")), 400, "ER-002-002");
    }

    @Test
    void signup_duplicateEmail_emailTaken_andNoCompanyLeft() {
        signup(request("my-shop", "owner@a.test")).expectStatus().isOk();
        expectError(signup(request("other-shop", "OWNER@a.test")), 409, "ER-001-010");
        assertThat(count("companies")).isEqualTo(1);
        assertThat(count("business_hours")).isEqualTo(7);
    }

    @Test
    void signup_weakPassword_rejected() {
        var body = request("my-shop", "owner@a.test");
        body.put("password", "password1");
        expectError(signup(body), 400, "ER-001-008");
        assertThat(count("companies")).isZero();
    }

    @Test
    void signup_invalidFields_listsEveryField() {
        var body = request("a_b", "not-an-email");
        body.put("shopName", " ");
        body.put("fullName", "");
        body.put("shopType", "BAKERY");
        body.put("locale", "fr");
        Map<?, ?> response = signup(body)
                .expectStatus()
                .isBadRequest()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody();
        List<?> errors = (List<?>) ((Map<?, ?>) response.get("data")).get("fieldErrors");
        assertThat(errors.stream()
                        .map(e -> String.valueOf(((Map<?, ?>) e).get("field")))
                        .toList())
                .contains("slug", "email", "shopName", "fullName", "shopType", "locale");
    }

    @Test
    void BR_C4_verifyEmail_activatesCompanyAndLogsIn() {
        signup(request("my-shop", "owner@a.test")).expectStatus().isOk();
        var result = verify(tokenFromMail())
                .expectStatus()
                .isOk()
                .expectBody(Map.class)
                .returnResult();
        assertThat(result.getResponseHeaders().getFirst(HttpHeaders.SET_COOKIE)).startsWith("rt=");
        String access = (String) ((Map<?, ?>) result.getResponseBody().get("data")).get("accessToken");
        http.get()
                .uri("/api/v1/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.data.company.status")
                .isEqualTo("ACTIVE");
        assertThat(count("users WHERE email_verified_at IS NOT NULL")).isEqualTo(1);
        assertThat(count("audit_logs WHERE action = 'COMPANY_ACTIVATED'")).isEqualTo(1);
        login().expectStatus().isOk();
    }

    @Test
    void verifyEmail_usedTwice_invalid() {
        signup(request("my-shop", "owner@a.test")).expectStatus().isOk();
        String token = tokenFromMail();
        verify(token).expectStatus().isOk();
        expectError(verify(token), 400, "ER-001-007");
    }

    @Test
    void verifyEmail_suspendedCompany_staysSuspended() {
        signup(request("my-shop", "owner@a.test")).expectStatus().isOk();
        String token = tokenFromMail();
        jdbc.sql("UPDATE companies SET status = 'SUSPENDED'").update();
        expectError(verify(token), 403, "ER-002-004");
        assertThat(count("companies WHERE status = 'SUSPENDED'")).isEqualTo(1);
    }

    @Test
    void loginBeforeVerify_emailNotVerified() {
        signup(request("my-shop", "owner@a.test")).expectStatus().isOk();
        expectError(login(), 403, "ER-001-004");
    }

    @Test
    void resend_sendsNewLinkAndCancelsOldOne() {
        signup(request("my-shop", "owner@a.test")).expectStatus().isOk();
        String first = tokenFromMail();
        resend("Owner@a.test").expectStatus().isOk();
        String second = tokenFromMail();
        assertThat(second).isNotEqualTo(first);
        expectError(verify(first), 400, "ER-001-007");
        verify(second).expectStatus().isOk();
    }

    @Test
    void resend_unknownOrVerifiedEmail_sameResponseNoEmail() {
        signup(request("my-shop", "owner@a.test")).expectStatus().isOk();
        verify(tokenFromMail()).expectStatus().isOk();
        resend("owner@a.test").expectStatus().isOk();
        resend("nobody@a.test").expectStatus().isOk();
        assertThat(outbox.runOnce()).isZero();
    }

    @Test
    void signup_sixthInHourFromSameIp_rateLimited() {
        for (int i = 0; i < 5; i++) {
            signup(request("shop-" + i, "owner" + i + "@a.test")).expectStatus().isOk();
        }
        signup(request("shop-6", "owner6@a.test")).expectStatus().isEqualTo(429);
    }

    private Map<String, Object> request(String slug, String email) {
        return new HashMap<>(Map.of(
                "email", email,
                "password", PASSWORD,
                "fullName", "Somchai",
                "shopName", "My Shop",
                "slug", slug,
                "shopType", "RETAIL_QUEUE",
                "locale", "en"));
    }

    private String tokenFromMail() {
        outbox.runOnce();
        Matcher matcher = TOKEN.matcher(mail.sent().getLast().html());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private RestTestClient.ResponseSpec signup(Map<String, Object> body) {
        return http.post().uri("/api/v1/signup").body(body).exchange();
    }

    private RestTestClient.ResponseSpec verify(String token) {
        return http.post()
                .uri("/api/v1/auth/verify-email")
                .body(Map.of("token", token))
                .exchange();
    }

    private RestTestClient.ResponseSpec resend(String email) {
        return http.post()
                .uri("/api/v1/signup/resend-verification")
                .body(Map.of("email", email))
                .exchange();
    }

    private RestTestClient.ResponseSpec login() {
        return http.post()
                .uri("/api/v1/auth/login")
                .body(Map.of("email", "owner@a.test", "password", PASSWORD))
                .exchange();
    }

    private void expectAvailability(String slug, boolean available, String reason, String normalized) {
        Map<?, ?> body = http.get()
                .uri("/api/v1/signup/slug-availability?slug={slug}", slug)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody();
        Map<?, ?> data = (Map<?, ?>) body.get("data");
        assertThat(data.get("available")).isEqualTo(available);
        assertThat(data.get("reason")).isEqualTo(reason);
        assertThat(data.get("normalized")).isEqualTo(normalized);
    }

    private long count(String fromWhere) {
        return jdbc.sql("SELECT count(*) FROM " + fromWhere).query(Long.class).single();
    }

    private static void expectError(RestTestClient.ResponseSpec response, int status, String code) {
        response.expectStatus()
                .isEqualTo(status)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo(code);
    }
}
