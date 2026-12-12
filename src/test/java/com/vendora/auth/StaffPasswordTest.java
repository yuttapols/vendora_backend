package com.vendora.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.auth.service.RefreshTokenService;
import com.vendora.common.notification.OutboxWorker;
import com.vendora.common.security.PrincipalType;
import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.AuthHelper;
import com.vendora.support.CapturingEmailSender;
import com.vendora.support.TestDataFactory;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.client.RestTestClient;

class StaffPasswordTest extends AbstractIntegrationTest {

    static final String OLD = "Coffee2026x";
    static final String NEW = "Espresso2027y";
    static final Pattern TOKEN = Pattern.compile("reset-password\\?token=([A-Za-z0-9_-]+)");
    static String oldHash;

    @Autowired
    PasswordEncoder encoder;

    @Autowired
    AuthHelper auth;

    @Autowired
    RefreshTokenService refreshTokens;

    @Autowired
    OutboxWorker outbox;

    @Autowired
    CapturingEmailSender mail;

    long owner;

    @BeforeEach
    void data() {
        if (oldHash == null) {
            oldHash = encoder.encode(OLD);
        }
        mail.reset();
        long shop = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        owner = TestDataFactory.staff(jdbc, shop, "owner@a.test", "ADMIN_COMPANY");
        TestDataFactory.password(jdbc, owner, oldHash);
    }

    @Test
    void changePassword_wrongCurrent_rejected() {
        String token = auth.staffToken(owner);
        expectError(change(token, "wrong-pass1", NEW), 400, "ER-001-009");
        login(OLD).expectStatus().isOk();
    }

    @Test
    void changePassword_guessingCurrent_locksAfterFiveTries() {
        String token = auth.staffToken(owner);
        for (int i = 0; i < 5; i++) {
            expectError(change(token, "wrong-pass1", NEW), 400, "ER-001-009");
        }
        expectError(change(token, OLD, NEW), 423, "ER-001-002");
    }

    @Test
    void changePassword_weakNewPassword_rejected() {
        expectError(change(auth.staffToken(owner), OLD, "password1"), 400, "ER-001-008");
        assertThat(tokenVersion()).isZero();
    }

    @Test
    void BR_U4_changePassword_killsOtherSessionsButReturnsNewTokens() {
        String oldAccess = auth.staffToken(owner);
        String otherDevice = refreshTokens.issue(PrincipalType.STAFF, owner, null, null, null);
        var result = change(oldAccess, OLD, NEW)
                .expectStatus()
                .isOk()
                .expectBody(Map.class)
                .returnResult();
        String newAccess = (String) ((Map<?, ?>) result.getResponseBody().get("data")).get("accessToken");
        String cookie = result.getResponseHeaders().getFirst(HttpHeaders.SET_COOKIE);
        me(oldAccess).expectStatus().isUnauthorized();
        me(newAccess).expectStatus().isOk();
        refresh(otherDevice).expectStatus().isUnauthorized();
        refresh(cookie.substring(3, cookie.indexOf(';'))).expectStatus().isOk();
        login(OLD).expectStatus().isUnauthorized();
        login(NEW).expectStatus().isOk();
        assertThat(auditActions()).contains("PASSWORD_CHANGED");
    }

    @Test
    void forgot_unknownEmail_sameResponseNoEmail() {
        var known = forgot("OWNER@a.test");
        var unknown = forgot("nobody@a.test");
        assertThat(known.get("displayMessage")).isEqualTo(unknown.get("displayMessage"));
        assertThat(known.get("status")).isEqualTo("C").isEqualTo(unknown.get("status"));
        assertThat(outbox.runOnce()).isEqualTo(1);
        assertThat(mail.sent()).extracting(CapturingEmailSender.Sent::to).containsExactly("owner@a.test");
    }

    @Test
    void forgot_disabledUser_getsNoEmail() {
        jdbc.sql("UPDATE users SET status = 'DISABLED'").update();
        forgot("owner@a.test");
        assertThat(outbox.runOnce()).isZero();
    }

    @Test
    void forgot_fourthRequestInHour_rateLimited() {
        for (int i = 0; i < 3; i++) {
            forgot("owner@a.test");
        }
        http.post()
                .uri("/api/v1/auth/forgot-password")
                .body(Map.of("email", "owner@a.test"))
                .exchange()
                .expectStatus()
                .isEqualTo(429);
    }

    @Test
    void reset_setsPasswordRevokesSessionsAndUnlocksAccount() {
        String oldAccess = auth.staffToken(owner);
        String otherDevice = refreshTokens.issue(PrincipalType.STAFF, owner, null, null, null);
        for (int i = 0; i < 5; i++) {
            login("wrong-pass1");
        }
        expectError(login(OLD), 423, "ER-001-002");
        reset(resetToken(), NEW).expectStatus().isOk();
        me(oldAccess).expectStatus().isUnauthorized();
        refresh(otherDevice).expectStatus().isUnauthorized();
        login(NEW).expectStatus().isOk();
        assertThat(auditActions()).contains("PASSWORD_RESET");
    }

    @Test
    void reset_tokenReuse_invalid() {
        String token = resetToken();
        reset(token, NEW).expectStatus().isOk();
        expectError(reset(token, "Another2028z"), 400, "ER-001-007");
    }

    @Test
    void reset_weakPassword_keepsTokenUsable() {
        String token = resetToken();
        expectError(reset(token, "short1"), 400, "ER-001-008");
        reset(token, NEW).expectStatus().isOk();
    }

    @Test
    void reset_userDisabledMeanwhile_invalid() {
        String token = resetToken();
        jdbc.sql("UPDATE users SET status = 'DISABLED'").update();
        expectError(reset(token, NEW), 400, "ER-001-007");
    }

    private String resetToken() {
        forgot("owner@a.test");
        outbox.runOnce();
        Matcher matcher = TOKEN.matcher(mail.sent().getLast().html());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private Map<?, ?> forgot(String email) {
        return http.post()
                .uri("/api/v1/auth/forgot-password")
                .body(Map.of("email", email))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody();
    }

    private RestTestClient.ResponseSpec change(String token, String current, String next) {
        return http.post()
                .uri("/api/v1/auth/change-password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .body(Map.of("currentPassword", current, "newPassword", next))
                .exchange();
    }

    private RestTestClient.ResponseSpec reset(String token, String next) {
        return http.post()
                .uri("/api/v1/auth/reset-password")
                .body(Map.of("token", token, "newPassword", next))
                .exchange();
    }

    private RestTestClient.ResponseSpec login(String password) {
        return http.post()
                .uri("/api/v1/auth/login")
                .body(Map.of("email", "owner@a.test", "password", password))
                .exchange();
    }

    private RestTestClient.ResponseSpec refresh(String token) {
        return http.post()
                .uri("/api/v1/auth/refresh")
                .header(HttpHeaders.COOKIE, "rt=" + token)
                .header(HttpHeaders.ORIGIN, "https://vendora.test")
                .header("X-Requested-With", "vendora")
                .exchange();
    }

    private RestTestClient.ResponseSpec me(String access) {
        return http.get()
                .uri("/api/v1/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + access)
                .exchange();
    }

    private int tokenVersion() {
        return jdbc.sql("SELECT token_version FROM users").query(Integer.class).single();
    }

    private List<String> auditActions() {
        return jdbc.sql("SELECT action FROM audit_logs").query(String.class).list();
    }

    private static void expectError(RestTestClient.ResponseSpec response, int status, String code) {
        response.expectStatus()
                .isEqualTo(status)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo(code);
    }
}
