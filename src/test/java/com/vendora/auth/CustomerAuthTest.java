package com.vendora.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.common.notification.OutboxWorker;
import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.AuthHelper;
import com.vendora.support.CapturingEmailSender;
import com.vendora.support.TestDataFactory;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.client.RestTestClient;

class CustomerAuthTest extends AbstractIntegrationTest {

    static final String PASSWORD = "Latte2026z";
    static final Pattern TOKEN = Pattern.compile("reset-password\\?token=([A-Za-z0-9_-]+)");

    @Autowired
    AuthHelper auth;

    @Autowired
    OutboxWorker outbox;

    @Autowired
    CapturingEmailSender mail;

    long shopA;
    long shopB;

    @BeforeEach
    void data() {
        mail.reset();
        shopA = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        shopB = TestDataFactory.company(jdbc, "shop-b", "RETAIL_QUEUE");
    }

    @Test
    void BR_U5_registerWithPhoneOnly_ok() {
        var result = register("shop-a", body("0812345678", null))
                .expectStatus()
                .isOk()
                .expectBody(Map.class)
                .returnResult();
        @SuppressWarnings("unchecked")
        Map<String, Object> data =
                (Map<String, Object>) result.getResponseBody().get("data");
        assertThat(data.get("accessToken")).isNotNull();
        assertThat(customerOf(data))
                .containsEntry("phone", "0812345678")
                .containsEntry("pointsBalance", 0)
                .containsEntry("displayName", "Mint");
        assertThat(data).doesNotContainKey("refreshToken");
        String cookie = result.getResponseHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertThat(cookie).startsWith("rt=").contains("Path=/api/v1/customer/shops/shop-a", "SameSite=Strict");
        assertThat(count("customers WHERE company_id = " + shopA)).isEqualTo(1);
    }

    @Test
    void BR_U5_registerWithoutPhoneOrEmail_validation() {
        Map<?, ?> response = register("shop-a", body(null, null))
                .expectStatus()
                .isBadRequest()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody();
        assertThat(response.get("errorCode")).isEqualTo("ER-000-001");
        assertThat(response.toString()).contains("phone", "email");
        expectError(register("shop-a", body("12345", null)), 400, "ER-000-001");
        var weak = body("0812345678", null);
        weak.put("password", "password1");
        expectError(register("shop-a", weak), 400, "ER-001-008");
    }

    @Test
    void BR_U5_samePhoneTwoShops_twoAccounts() {
        register("shop-a", body("0812345678", null)).expectStatus().isOk();
        register("shop-b", body("0812345678", null)).expectStatus().isOk();
        assertThat(count("customers")).isEqualTo(2);
    }

    @Test
    void BR_U5_samePhoneSameShop_alreadyExists() {
        register("shop-a", body("0812345678", "mint@x.test")).expectStatus().isOk();
        expectError(register("shop-a", body("0812345678", null)), 409, "ER-001-011");
        expectError(register("shop-a", body(null, "MINT@x.test")), 409, "ER-001-011");
    }

    @Test
    void login_byPhoneAndByEmail() {
        register("shop-a", body("0812345678", "mint@x.test")).expectStatus().isOk();
        login("shop-a", "0812345678", PASSWORD).expectStatus().isOk();
        login("shop-a", " Mint@X.test ", PASSWORD).expectStatus().isOk();
        expectError(login("shop-a", "0812345678", "Wrong2026z"), 401, "ER-001-001");
        expectError(login("shop-b", "0812345678", PASSWORD), 401, "ER-001-001");
    }

    @Test
    void login_fiveFailures_locksThisShopOnly() {
        register("shop-a", body("0812345678", null)).expectStatus().isOk();
        register("shop-b", body("0812345678", null)).expectStatus().isOk();
        for (int i = 0; i < 5; i++) {
            login("shop-a", "0812345678", "Wrong2026z");
        }
        expectError(login("shop-a", "0812345678", PASSWORD), 423, "ER-001-002");
        login("shop-b", "0812345678", PASSWORD).expectStatus().isOk();
    }

    @Test
    void customerToken_onOtherShop_tenantMismatch() {
        String token = customerToken("shop-a");
        me("shop-a", token).expectStatus().isOk();
        expectError(me("shop-b", token), 403, "ER-001-013");
    }

    @Test
    void customerToken_onAdminRoute_403() {
        String token = customerToken("shop-a");
        http.get()
                .uri("/api/v1/admin/settings/profile")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus()
                .isForbidden();
        String staff = auth.staffToken(TestDataFactory.staff(jdbc, shopA, "owner@a.test", "ADMIN_COMPANY"));
        me("shop-a", staff).expectStatus().isForbidden();
    }

    @Test
    void refreshCookiePathIsShopScoped() {
        String cookie = register("shop-a", body("0812345678", null))
                .expectStatus()
                .isOk()
                .expectBody()
                .returnResult()
                .getResponseHeaders()
                .getFirst(HttpHeaders.SET_COOKIE);
        String raw = cookie.substring(3, cookie.indexOf(';'));
        String rotated = refresh("shop-a", raw)
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.data.customer.phone")
                .isEqualTo("0812345678")
                .returnResult()
                .getResponseHeaders()
                .getFirst(HttpHeaders.SET_COOKIE);
        assertThat(rotated).contains("Path=/api/v1/customer/shops/shop-a");
        refresh("shop-a", raw).expectStatus().isUnauthorized();
        refresh("shop-b", rotated.substring(3, rotated.indexOf(';')))
                .expectStatus()
                .isUnauthorized();
    }

    @Test
    void me_patchUpdatesProfile_logoutRevokes() {
        var result = register("shop-a", body("0812345678", null))
                .expectStatus()
                .isOk()
                .expectBody(Map.class)
                .returnResult();
        String token = (String) ((Map<?, ?>) result.getResponseBody().get("data")).get("accessToken");
        http.patch()
                .uri("/api/v1/customer/shops/shop-a/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .body(Map.of("displayName", "Mint P.", "locale", "en"))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.data.displayName")
                .isEqualTo("Mint P.")
                .jsonPath("$.data.locale")
                .isEqualTo("en");
        http.post()
                .uri("/api/v1/customer/shops/shop-a/logout")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(
                        HttpHeaders.COOKIE,
                        result.getResponseHeaders()
                                .getFirst(HttpHeaders.SET_COOKIE)
                                .split(";")[0])
                .exchange()
                .expectStatus()
                .isOk();
        assertThat(count("refresh_tokens WHERE revoked_at IS NULL")).isZero();
    }

    @Test
    void forgot_phoneOnlyAccount_noEmailSent() {
        register("shop-a", body("0812345678", null)).expectStatus().isOk();
        forgot("shop-a", "nobody@x.test").expectStatus().isOk();
        assertThat(outbox.runOnce()).isZero();
    }

    @Test
    void forgotAndReset_changesPasswordForThisShopOnly() {
        register("shop-a", body(null, "mint@x.test")).expectStatus().isOk();
        register("shop-b", body(null, "mint@x.test")).expectStatus().isOk();
        forgot("shop-a", "mint@x.test").expectStatus().isOk();
        assertThat(outbox.runOnce()).isEqualTo(1);
        String html = mail.sent().getLast().html();
        assertThat(html).contains("/s/shop-a/reset-password");
        Matcher matcher = TOKEN.matcher(html);
        assertThat(matcher.find()).isTrue();
        String token = matcher.group(1);
        expectError(reset("shop-b", token, "Mocha2027y"), 400, "ER-001-007");
        reset("shop-a", token, "Mocha2027y").expectStatus().isOk();
        login("shop-a", "mint@x.test", "Mocha2027y").expectStatus().isOk();
        login("shop-b", "mint@x.test", PASSWORD).expectStatus().isOk();
    }

    @Test
    void suspendedShop_registerRejected() {
        jdbc.sql("UPDATE companies SET status = 'SUSPENDED' WHERE id = :id")
                .param("id", shopA)
                .update();
        expectError(register("shop-a", body("0812345678", null)), 404, "ER-002-005");
        jdbc.sql("UPDATE companies SET status = 'ACTIVE', is_published = FALSE WHERE id = :id")
                .param("id", shopA)
                .update();
        expectError(register("shop-a", body("0812345678", null)), 404, "ER-002-005");
    }

    @Test
    void disabledCustomer_cannotLogin() {
        register("shop-a", body("0812345678", null)).expectStatus().isOk();
        jdbc.sql("UPDATE customers SET status = 'DISABLED'").update();
        expectError(login("shop-a", "0812345678", PASSWORD), 403, "ER-001-003");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> customerOf(Map<String, Object> data) {
        return (Map<String, Object>) data.get("customer");
    }

    private String customerToken(String slug) {
        var result = register(slug, body("0899999999", null))
                .expectStatus()
                .isOk()
                .expectBody(Map.class)
                .returnResult();
        return (String) ((Map<?, ?>) result.getResponseBody().get("data")).get("accessToken");
    }

    private static Map<String, Object> body(String phone, String email) {
        Map<String, Object> body = new HashMap<>(Map.of("password", PASSWORD, "displayName", "Mint"));
        if (phone != null) {
            body.put("phone", phone);
        }
        if (email != null) {
            body.put("email", email);
        }
        return body;
    }

    private RestTestClient.ResponseSpec register(String slug, Map<String, Object> body) {
        return http.post()
                .uri("/api/v1/customer/shops/{slug}/register", slug)
                .body(body)
                .exchange();
    }

    private RestTestClient.ResponseSpec login(String slug, String identifier, String password) {
        return http.post()
                .uri("/api/v1/customer/shops/{slug}/login", slug)
                .body(Map.of("identifier", identifier, "password", password))
                .exchange();
    }

    private RestTestClient.ResponseSpec refresh(String slug, String raw) {
        return http.post()
                .uri("/api/v1/customer/shops/{slug}/refresh", slug)
                .header(HttpHeaders.COOKIE, "rt=" + raw)
                .header(HttpHeaders.ORIGIN, "https://vendora.test")
                .header("X-Requested-With", "vendora")
                .exchange();
    }

    private RestTestClient.ResponseSpec forgot(String slug, String email) {
        return http.post()
                .uri("/api/v1/customer/shops/{slug}/forgot-password", slug)
                .body(Map.of("email", email))
                .exchange();
    }

    private RestTestClient.ResponseSpec reset(String slug, String token, String password) {
        return http.post()
                .uri("/api/v1/customer/shops/{slug}/reset-password", slug)
                .body(Map.of("token", token, "newPassword", password))
                .exchange();
    }

    private RestTestClient.ResponseSpec me(String slug, String token) {
        return http.get()
                .uri("/api/v1/customer/shops/{slug}/me", slug)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange();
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
