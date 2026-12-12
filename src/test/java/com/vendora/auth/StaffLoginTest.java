package com.vendora.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.AuthHelper;
import com.vendora.support.TestDataFactory;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.client.RestTestClient;

class StaffLoginTest extends AbstractIntegrationTest {

    static final String PASSWORD = "Coffee2026x";
    static String passwordHash;

    @Autowired
    PasswordEncoder encoder;

    @Autowired
    AuthHelper auth;

    long shop;
    long owner;

    @BeforeEach
    void data() {
        if (passwordHash == null) {
            passwordHash = encoder.encode(PASSWORD);
        }
        shop = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        owner = TestDataFactory.staff(jdbc, shop, "owner@a.test", "ADMIN_COMPANY");
        TestDataFactory.password(jdbc, owner, passwordHash);
    }

    // upper('ı') is 'I': a look-alike address must not match, or both accounts stop working.
    @Test
    void lookAlikeEmail_doesNotBlockTheRealAccount() {
        long real = TestDataFactory.staff(jdbc, shop, "sis@a.test", "EMPLOYEE");
        TestDataFactory.password(jdbc, real, passwordHash);
        TestDataFactory.staff(jdbc, shop, "s\u0131s@a.test", "EMPLOYEE");
        TestDataFactory.staff(jdbc, shop, "\u017Fis@a.test", "EMPLOYEE");
        login("sis@a.test", PASSWORD).expectStatus().isOk();
        login("SIS@A.test", PASSWORD).expectStatus().isOk();
    }

    @Test
    void passwordHash_isBcryptCost12() {
        assertThat(passwordHash).startsWith("{bcrypt}$2a$12$");
    }

    @Test
    void login_success_returnsAccessTokenAndRtCookie() {
        var result = login("owner@a.test", PASSWORD)
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.data.accessToken")
                .isNotEmpty()
                .jsonPath("$.data.expiresIn")
                .isEqualTo(900)
                .jsonPath("$.data.user.email")
                .isEqualTo("owner@a.test")
                .jsonPath("$.data.user.role")
                .isEqualTo("ADMIN_COMPANY")
                .jsonPath("$.data.refreshToken")
                .doesNotExist()
                .returnResult();
        String cookie = result.getResponseHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertThat(cookie)
                .startsWith("rt=")
                .contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/api/v1/auth", "Max-Age=1209600");
        String raw = cookie.substring(3, cookie.indexOf(';'));
        assertThat(jdbc.sql("SELECT token_hash FROM refresh_tokens")
                        .query(String.class)
                        .single())
                .isNotEqualTo(raw)
                .hasSize(64);
        assertThat(jdbc.sql("SELECT last_login_at IS NOT NULL FROM users WHERE id = :id")
                        .param("id", owner)
                        .query(Boolean.class)
                        .single())
                .isTrue();
    }

    @Test
    void login_nativeClient_getsRefreshTokenInBody() {
        http.post()
                .uri("/api/v1/auth/login")
                .header("X-Client", "native")
                .body(Map.of("email", "owner@a.test", "password", PASSWORD))
                .exchange()
                .expectBody()
                .jsonPath("$.data.refreshToken")
                .isNotEmpty();
    }

    @Test
    void login_emailIsCaseInsensitive() {
        login(" Owner@A.test ", PASSWORD).expectStatus().isOk();
    }

    @Test
    void BR_U3_fiveFailures_locksAccountFor15Minutes() {
        for (int i = 0; i < 5; i++) {
            expectError(login("owner@a.test", "wrong-pass1"), 401, "ER-001-001");
        }
        login("owner@a.test", PASSWORD)
                .expectStatus()
                .isEqualTo(423)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-001-002")
                .jsonPath("$.displayMessage")
                .value(String.class, m -> assertThat(m).contains("15"));
        clock.advance(Duration.ofMinutes(14));
        expectError(login("owner@a.test", PASSWORD), 423, "ER-001-002");
        clock.advance(Duration.ofMinutes(1));
        login("owner@a.test", PASSWORD).expectStatus().isOk();
    }

    @Test
    void BR_U3_successResetsFailureCount() {
        for (int i = 0; i < 4; i++) {
            login("owner@a.test", "wrong-pass1");
        }
        login("owner@a.test", PASSWORD).expectStatus().isOk();
        clock.advance(Duration.ofMinutes(1));
        expectError(login("owner@a.test", "wrong-pass1"), 401, "ER-001-001");
        login("owner@a.test", PASSWORD).expectStatus().isOk();
    }

    @Test
    void BR_U3_lockoutCountsAcrossEmailCase() {
        for (int i = 0; i < 3; i++) {
            login("Owner@a.test", "wrong-pass1");
        }
        for (int i = 0; i < 2; i++) {
            login("owner@a.test", "wrong-pass1");
        }
        expectError(login("owner@a.test", PASSWORD), 423, "ER-001-002");
    }

    @Test
    void BR_U3_twentyFailuresFromOneIp_blocksIp() {
        for (int i = 0; i < 20; i++) {
            if (i == 10) {
                clock.advance(Duration.ofMinutes(1));
            }
            expectError(login("nobody" + i + "@a.test", "wrong-pass1"), 401, "ER-001-001");
        }
        clock.advance(Duration.ofMinutes(1));
        expectError(login("owner@a.test", PASSWORD), 423, "ER-001-002");
        clock.advance(Duration.ofMinutes(15));
        login("owner@a.test", PASSWORD).expectStatus().isOk();
    }

    @Test
    void login_unknownEmailAndWrongPassword_sameErrorCode() {
        expectError(login("nobody@a.test", "wrong-pass1"), 401, "ER-001-001");
        expectError(login("owner@a.test", "wrong-pass1"), 401, "ER-001-001");
    }

    @Test
    void login_invitedUserWithoutPassword_looksLikeWrongPassword() {
        jdbc.sql("UPDATE users SET status = 'INVITED', password_hash = NULL").update();
        expectError(login("owner@a.test", PASSWORD), 401, "ER-001-001");
    }

    @Test
    void login_passwordLongerThan72Bytes_isJustWrong() {
        expectError(login("owner@a.test", "ก".repeat(60) + "1"), 401, "ER-001-001");
    }

    @Test
    void login_blankFields_returnsFieldErrors() {
        Map<String, String> body = new HashMap<>();
        body.put("email", "not-an-email");
        body.put("password", "");
        http.post()
                .uri("/api/v1/auth/login")
                .body(body)
                .exchange()
                .expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.data.fieldErrors.length()")
                .isEqualTo(2);
    }

    @Test
    void login_disabledUser_returnsAccountDisabled() {
        jdbc.sql("UPDATE users SET status = 'DISABLED'").update();
        expectError(login("owner@a.test", PASSWORD), 403, "ER-001-003");
        expectError(login("owner@a.test", "wrong-pass1"), 401, "ER-001-001");
    }

    @Test
    void login_unverifiedOwner_returnsEmailNotVerified() {
        jdbc.sql("UPDATE users SET email_verified_at = NULL").update();
        expectError(login("owner@a.test", PASSWORD), 403, "ER-001-004");
    }

    @Test
    void login_suspendedCompany_returnsCompanySuspended() {
        jdbc.sql("UPDATE companies SET status = 'SUSPENDED'").update();
        expectError(login("owner@a.test", PASSWORD), 403, "ER-002-004");
    }

    @Test
    void me_returnsCompanyThemeAndCapabilities() {
        me(auth.staffToken(owner))
                .jsonPath("$.data.user.id")
                .isEqualTo((int) owner)
                .jsonPath("$.data.company.slug")
                .isEqualTo("shop-a")
                .jsonPath("$.data.company.theme.preset")
                .isEqualTo("vendora")
                .jsonPath("$.data.capabilities")
                .isEqualTo(List.of("QUEUE_ORDERING", "STOCK"))
                .jsonPath("$.data.permissions")
                .isEqualTo(List.of("MANAGE_STAFF", "MANAGE_SETTINGS", "ADJUST_STOCK", "VIEW_REPORTS"));
    }

    @Test
    void me_employeePermissions_followShopSettings() {
        long employee = TestDataFactory.staff(jdbc, shop, "emp@a.test", "EMPLOYEE");
        me(auth.staffToken(employee)).jsonPath("$.data.permissions").isEqualTo(List.of());
        jdbc.sql("UPDATE companies SET employee_can_adjust_stock = TRUE").update();
        me(auth.staffToken(employee)).jsonPath("$.data.permissions").isEqualTo(List.of("ADJUST_STOCK"));
    }

    @Test
    void me_superAdmin_hasNullCompany() {
        me(auth.superAdminToken(TestDataFactory.superAdmin(jdbc, "root@vendora.test")))
                .jsonPath("$.data.user.role")
                .isEqualTo("SUPER_ADMIN")
                .jsonPath("$.data.company")
                .doesNotExist()
                .jsonPath("$.data.permissions")
                .isEqualTo(List.of("CONSOLE"));
    }

    @Test
    void me_customerToken_isForbidden() {
        long customer = TestDataFactory.customer(jdbc, shop, "0811111111");
        http.get()
                .uri("/api/v1/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.customerToken(customer, shop))
                .exchange()
                .expectStatus()
                .isForbidden();
    }

    @Test
    void login_writesAuditLoginSuccess() {
        login("owner@a.test", PASSWORD).expectStatus().isOk();
        Map<String, Object> row = audit();
        assertThat(row)
                .containsEntry("action", "LOGIN_SUCCESS")
                .containsEntry("actor_type", "STAFF")
                .containsEntry("actor_id", owner)
                .containsEntry("company_id", shop)
                .containsEntry("ip", "203.0.113.9")
                .containsEntry("user_agent", "JUnit");
    }

    @Test
    void loginFailed_auditHasReasonAndMaskedEmail_butNoPassword() {
        login("nobody@a.test", "secret-typed-1");
        Map<String, Object> row = audit();
        assertThat(row).containsEntry("action", "LOGIN_FAILED").containsEntry("actor_type", "GUEST");
        assertThat((String) row.get("detail"))
                .contains("INVALID_CREDENTIALS", "n***@a.test")
                .doesNotContain("secret-typed-1", "nobody");
    }

    @Test
    void lockedAttempts_doNotAddAuditRows() {
        for (int i = 0; i < 9; i++) {
            login("owner@a.test", "wrong-pass1");
        }
        assertThat(jdbc.sql("SELECT count(*) FROM audit_logs")
                        .query(Integer.class)
                        .single())
                .isEqualTo(5);
    }

    private Map<String, Object> audit() {
        return jdbc.sql("""
                        SELECT action, actor_type, actor_id, company_id, host(ip) AS ip, user_agent,
                               detail::text AS detail
                        FROM audit_logs
                        """).query().singleRow();
    }

    private RestTestClient.BodyContentSpec me(String token) {
        return http.get()
                .uri("/api/v1/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody();
    }

    private RestTestClient.ResponseSpec login(String email, String password) {
        return http.post()
                .uri("/api/v1/auth/login")
                .header("X-Forwarded-For", "203.0.113.9")
                .header(HttpHeaders.USER_AGENT, "JUnit")
                .header(HttpHeaders.ACCEPT_LANGUAGE, "en")
                .body(Map.of("email", email, "password", password))
                .exchange();
    }

    private static void expectError(RestTestClient.ResponseSpec response, int status, String code) {
        response.expectStatus()
                .isEqualTo(status)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo(code);
    }
}
