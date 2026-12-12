package com.vendora.staff;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.common.notification.OutboxWorker;
import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.AuthHelper;
import com.vendora.support.CapturingEmailSender;
import com.vendora.support.TestDataFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.client.RestTestClient;

class StaffManagementTest extends AbstractIntegrationTest {

    static final Pattern TOKEN = Pattern.compile("accept-invite\\?token=([A-Za-z0-9_-]+)");
    static final String PASSWORD = "Barista2026q";

    @Autowired
    AuthHelper auth;

    @Autowired
    OutboxWorker outbox;

    @Autowired
    CapturingEmailSender mail;

    @Autowired
    com.vendora.auth.service.RefreshTokenService refreshTokens;

    long shop;
    long ownerId;
    String owner;

    @BeforeEach
    void data() {
        mail.reset();
        shop = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        ownerId = TestDataFactory.staff(jdbc, shop, "owner@a.test", "ADMIN_COMPANY");
        owner = auth.staffToken(ownerId);
    }

    @Test
    void invite_createsInvitedUserAndInviteEmail() {
        invite("new@a.test", "EMPLOYEE").expectStatus().isOk();
        assertThat(count("users WHERE email = 'new@a.test' AND status = 'INVITED' AND password_hash IS NULL"))
                .isEqualTo(1);
        assertThat(count("audit_logs WHERE action = 'STAFF_INVITED'")).isEqualTo(1);
        assertThat(outbox.runOnce()).isEqualTo(1);
        assertThat(mail.sent().getFirst().to()).isEqualTo("new@a.test");
        assertThat(mail.sent().getFirst().html()).contains("Shop shop-a");
        List<?> list = (List<?>)
                body(call(HttpMethod.GET, owner, "/admin/staff", null)).get("data");
        assertThat(list).hasSize(2);
        assertThat(list.toString()).contains("new@a.test", "INVITED").doesNotContain("password");
    }

    @Test
    void invite_emailUsedInOtherShop_emailTaken() {
        long other = TestDataFactory.company(jdbc, "shop-b", "RETAIL_QUEUE");
        TestDataFactory.staff(jdbc, other, "taken@b.test", "EMPLOYEE");
        expectError(invite("TAKEN@b.test", "EMPLOYEE"), 409, "ER-001-010");
        assertThat(outbox.runOnce()).isZero();
    }

    @Test
    void invites_areLimitedPerShop() {
        for (int i = 0; i < 20; i++) {
            invite("new" + i + "@a.test", "EMPLOYEE").expectStatus().isOk();
        }
        expectError(invite("one-more@a.test", "EMPLOYEE"), 429, "ER-000-007");
    }

    @Test
    void invites_areLimitedPerRecipient() {
        invite("new@a.test", "EMPLOYEE").expectStatus().isOk();
        long id = jdbc.sql("SELECT id FROM users WHERE email = 'new@a.test'")
                .query(Long.class)
                .single();
        for (int i = 0; i < 2; i++) {
            call(HttpMethod.POST, owner, "/admin/staff/" + id + "/resend-invite", null)
                    .expectStatus()
                    .isOk();
        }
        expectError(call(HttpMethod.POST, owner, "/admin/staff/" + id + "/resend-invite", null), 429, "ER-000-007");
    }

    // Otherwise any shop could use up the quota of somebody else's invited staff.
    @Test
    void invitingAnEmailOfAnotherShop_doesNotBlockItsResend() {
        invite("new@a.test", "EMPLOYEE").expectStatus().isOk();
        long id = jdbc.sql("SELECT id FROM users WHERE email = 'new@a.test'")
                .query(Long.class)
                .single();
        long shopB = TestDataFactory.company(jdbc, "shop-b", "RETAIL_QUEUE");
        String ownerB = auth.staffToken(TestDataFactory.staff(jdbc, shopB, "owner@b.test", "ADMIN_COMPANY"));
        Map<String, Object> body = Map.of("email", "new@a.test", "fullName", "X", "role", "EMPLOYEE");
        for (int i = 0; i < 4; i++) {
            expectError(call(HttpMethod.POST, ownerB, "/admin/staff/invite", body), 409, "ER-001-010");
        }
        call(HttpMethod.POST, owner, "/admin/staff/" + id + "/resend-invite", null)
                .expectStatus()
                .isOk();
    }

    @Test
    void invite_superAdminRoleOrBadEmail_validation() {
        expectError(invite("x@a.test", "SUPER_ADMIN"), 400, "ER-000-001");
        expectError(invite("not-an-email", "EMPLOYEE"), 400, "ER-000-001");
    }

    @Test
    void BR_C8_cannotDisableLastAdmin() {
        expectError(patch(owner, ownerId, Map.of("status", "DISABLED")), 409, "ER-001-012");
        expectError(patch(owner, ownerId, Map.of("role", "EMPLOYEE")), 409, "ER-001-012");
        long second = TestDataFactory.staff(jdbc, shop, "second@a.test", "ADMIN_COMPANY");
        patch(owner, second, Map.of("role", "EMPLOYEE")).expectStatus().isOk();
        expectError(patch(owner, ownerId, Map.of("status", "DISABLED")), 409, "ER-001-012");
    }

    @Test
    void BR_C8_invitedAdminDoesNotCount() {
        invite("admin2@a.test", "ADMIN_COMPANY").expectStatus().isOk();
        expectError(patch(owner, ownerId, Map.of("status", "DISABLED")), 409, "ER-001-012");
    }

    @Test
    void BR_C8_concurrentDisableOfTwoAdmins_oneFails() throws Exception {
        long secondId = TestDataFactory.staff(jdbc, shop, "second@a.test", "ADMIN_COMPANY");
        String second = auth.staffToken(secondId);
        for (int round = 0; round < 5; round++) {
            jdbc.sql("UPDATE users SET status = 'ACTIVE'").update();
            CountDownLatch start = new CountDownLatch(1);
            String tokenA = owner;
            String tokenB = second;
            var a = CompletableFuture.supplyAsync(() -> status(start, tokenA, secondId));
            var b = CompletableFuture.supplyAsync(() -> status(start, tokenB, ownerId));
            start.countDown();
            List<Integer> statuses = new ArrayList<>(List.of(a.get(), b.get()));
            statuses.sort(null);
            assertThat(statuses).as("round " + round).isIn(List.of(200, 409), List.of(200, 401), List.of(200, 403));
            assertThat(count("users WHERE role = 'ADMIN_COMPANY' AND status = 'ACTIVE'"))
                    .isEqualTo(1);
            owner = auth.staffToken(ownerId);
            second = auth.staffToken(secondId);
        }
    }

    @Test
    void BR_U4_disableUser_oldTokenRejectedImmediately() {
        long empId = TestDataFactory.staff(jdbc, shop, "emp@a.test", "EMPLOYEE");
        String emp = auth.staffToken(empId);
        String refresh = refreshTokens.issue(auth.staff(empId), null, null);
        call(HttpMethod.GET, emp, "/auth/me", null).expectStatus().isOk();
        patch(owner, empId, Map.of("status", "DISABLED")).expectStatus().isOk();
        call(HttpMethod.GET, emp, "/auth/me", null).expectStatus().isUnauthorized();
        assertThat(count("refresh_tokens WHERE revoked_at IS NULL")).isZero();
        assertThat(refresh).isNotBlank();
        assertThat(count("audit_logs WHERE action = 'STAFF_UPDATED'")).isEqualTo(1);
    }

    @Test
    void roleChange_oldTokenRejected_enableKeepsToken() {
        long empId = TestDataFactory.staff(jdbc, shop, "emp@a.test", "EMPLOYEE");
        String emp = auth.staffToken(empId);
        patch(owner, empId, Map.of("role", "ADMIN_COMPANY")).expectStatus().isOk();
        call(HttpMethod.GET, emp, "/auth/me", null).expectStatus().isUnauthorized();
        patch(owner, empId, Map.of("role", "ADMIN_COMPANY")).expectStatus().isOk();
        assertThat(count("audit_logs WHERE action = 'STAFF_UPDATED'"))
                .as("no-op writes no audit")
                .isEqualTo(1);
    }

    @Test
    void patchInvitedUserToActive_validation() {
        invite("new@a.test", "EMPLOYEE").expectStatus().isOk();
        long id = jdbc.sql("SELECT id FROM users WHERE email = 'new@a.test'")
                .query(Long.class)
                .single();
        expectError(patch(owner, id, Map.of("status", "ACTIVE")), 400, "ER-000-001");
        expectError(patch(owner, id, Map.of("status", "SLEEPING")), 400, "ER-000-001");
    }

    @Test
    void acceptInvite_activatesAndLogsIn() {
        invite("new@a.test", "EMPLOYEE").expectStatus().isOk();
        var result = accept(inviteToken(), "Noi", PASSWORD)
                .expectStatus()
                .isOk()
                .expectBody(Map.class)
                .returnResult();
        assertThat(result.getResponseHeaders().getFirst(HttpHeaders.SET_COOKIE)).startsWith("rt=");
        assertThat(count("users WHERE email = 'new@a.test' AND status = 'ACTIVE' AND full_name = 'Noi'"
                        + " AND email_verified_at IS NOT NULL"))
                .isEqualTo(1);
        http.post()
                .uri("/api/v1/auth/login")
                .body(Map.of("email", "new@a.test", "password", PASSWORD))
                .exchange()
                .expectStatus()
                .isOk();
    }

    @Test
    void acceptInvite_weakPassword_keepsInviteUsable() {
        invite("new@a.test", "EMPLOYEE").expectStatus().isOk();
        String token = inviteToken();
        expectError(accept(token, "Noi", "password1"), 400, "ER-001-008");
        accept(token, "Noi", PASSWORD).expectStatus().isOk();
        expectError(accept(token, "Noi", PASSWORD), 400, "ER-001-007");
    }

    @Test
    void acceptInvite_after72h_invalid() {
        invite("new@a.test", "EMPLOYEE").expectStatus().isOk();
        String token = inviteToken();
        clock.advance(Duration.ofHours(72).plusMinutes(1));
        expectError(accept(token, "Noi", PASSWORD), 400, "ER-001-007");
    }

    @Test
    void acceptInvite_cancelledInvite_invalid() {
        invite("new@a.test", "EMPLOYEE").expectStatus().isOk();
        String token = inviteToken();
        long id = jdbc.sql("SELECT id FROM users WHERE email = 'new@a.test'")
                .query(Long.class)
                .single();
        patch(owner, id, Map.of("status", "DISABLED")).expectStatus().isOk();
        expectError(accept(token, "Noi", PASSWORD), 400, "ER-001-007");
    }

    @Test
    void resendInvite_newLinkOldOneCancelled_onlyForInvited() {
        invite("new@a.test", "EMPLOYEE").expectStatus().isOk();
        String first = inviteToken();
        long id = jdbc.sql("SELECT id FROM users WHERE email = 'new@a.test'")
                .query(Long.class)
                .single();
        call(HttpMethod.POST, owner, "/admin/staff/" + id + "/resend-invite", null)
                .expectStatus()
                .isOk();
        String second = inviteToken();
        expectError(accept(first, "Noi", PASSWORD), 400, "ER-001-007");
        accept(second, "Noi", PASSWORD).expectStatus().isOk();
        expectError(call(HttpMethod.POST, owner, "/admin/staff/" + id + "/resend-invite", null), 400, "ER-000-001");
    }

    @Test
    void employee_cannotListStaff_403() {
        String emp = auth.staffToken(TestDataFactory.staff(jdbc, shop, "emp@a.test", "EMPLOYEE"));
        call(HttpMethod.GET, emp, "/admin/staff", null).expectStatus().isForbidden();
        call(
                        HttpMethod.POST,
                        emp,
                        "/admin/staff/invite",
                        Map.of("email", "x@a.test", "fullName", "X", "role", "EMPLOYEE"))
                .expectStatus()
                .isForbidden();
    }

    @Test
    void patchStaffOfOtherShop_404() {
        long other = TestDataFactory.company(jdbc, "shop-b", "RETAIL_QUEUE");
        long foreign = TestDataFactory.staff(jdbc, other, "emp@b.test", "EMPLOYEE");
        expectError(patch(owner, foreign, Map.of("status", "DISABLED")), 404, "ER-000-004");
        expectError(
                call(HttpMethod.POST, owner, "/admin/staff/" + foreign + "/resend-invite", null), 404, "ER-000-004");
        assertThat(count("users WHERE id = " + foreign + " AND status = 'ACTIVE'"))
                .isEqualTo(1);
    }

    private int status(CountDownLatch start, String token, long target) {
        try {
            start.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return patch(token, target, Map.of("status", "DISABLED"))
                .expectBody(String.class)
                .returnResult()
                .getStatus()
                .value();
    }

    private String inviteToken() {
        outbox.runOnce();
        Matcher matcher = TOKEN.matcher(mail.sent().getLast().html());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private RestTestClient.ResponseSpec invite(String email, String role) {
        return call(
                HttpMethod.POST, owner, "/admin/staff/invite", Map.of("email", email, "fullName", "New", "role", role));
    }

    private RestTestClient.ResponseSpec patch(String token, long id, Map<String, Object> body) {
        return call(HttpMethod.PATCH, token, "/admin/staff/" + id, body);
    }

    private RestTestClient.ResponseSpec accept(String token, String fullName, String password) {
        return http.post()
                .uri("/api/v1/auth/accept-invite")
                .body(Map.of("token", token, "fullName", fullName, "password", password))
                .exchange();
    }

    private RestTestClient.ResponseSpec call(HttpMethod method, String token, String path, Object body) {
        var request = http.method(method).uri("/api/v1" + path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        return body == null ? request.exchange() : request.body(body).exchange();
    }

    private static Map<?, ?> body(RestTestClient.ResponseSpec response) {
        return response.expectStatus()
                .isOk()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody();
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
