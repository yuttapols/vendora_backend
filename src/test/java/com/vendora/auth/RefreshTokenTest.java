package com.vendora.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vendora.auth.service.RefreshTokenService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.security.SessionRevoker;
import com.vendora.common.security.TokenHasher;
import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.AuthHelper;
import com.vendora.support.TestDataFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.transaction.support.TransactionTemplate;

class RefreshTokenTest extends AbstractIntegrationTest {

    static final String ORIGIN = "https://vendora.test";

    @Autowired
    RefreshTokenService refreshTokens;

    @Autowired
    AuthHelper auth;

    @Autowired
    SessionRevoker revoker;

    @Autowired
    TransactionTemplate tx;

    long shop;
    long owner;

    @BeforeEach
    void data() {
        shop = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        owner = TestDataFactory.staff(jdbc, shop, "owner@a.test", "ADMIN_COMPANY");
    }

    @Test
    void refresh_rotatesAndOldTokenIsRevokedWithReplacedBy() {
        String first = issue();
        EntityExchangeResult<byte[]> result = refresh(first)
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.data.accessToken")
                .isNotEmpty()
                .jsonPath("$.data.user.id")
                .isEqualTo((int) owner)
                .jsonPath("$.data.refreshToken")
                .doesNotExist()
                .returnResult();
        String second = cookie(result);
        assertThat(second).isNotEqualTo(first);
        Map<String, Object> old = row(first);
        Map<String, Object> next = row(second);
        assertThat(old.get("revoked_at")).isNotNull();
        assertThat(old.get("replaced_by_id")).isEqualTo(next.get("id"));
        assertThat(old.get("family_id")).isEqualTo(next.get("family_id"));
        refresh(second).expectStatus().isOk();
    }

    @Test
    void refreshReuse_revokesWholeFamilyAndBumpsTokenVersion() {
        String access = auth.staffToken(owner);
        String first = issue();
        String second = cookie(refresh(first).expectBody().returnResult());
        expectError(refresh(first), 401, "ER-001-006");
        refresh(second).expectStatus().isUnauthorized();
        me(access).expectStatus().isUnauthorized();
        assertThat(jdbc.sql("SELECT action FROM audit_logs").query(String.class).list())
                .containsExactly("REFRESH_REUSED");
    }

    // Otherwise anyone holding one old token could log the user out forever.
    @Test
    void replayingAfterFamilyIsDead_doesNotBumpAgain() {
        String first = issue();
        refresh(first);
        refresh(first);
        int version = tokenVersion();
        refresh(first).expectStatus().isUnauthorized();
        assertThat(tokenVersion()).isEqualTo(version).isEqualTo(1);
    }

    @Test
    void concurrentRefresh_issuesExactlyOneNewToken() throws Exception {
        String token = issue();
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                calls.add(pool.submit(() -> {
                    start.await();
                    return refresh(token)
                            .expectBody()
                            .returnResult()
                            .getStatus()
                            .value();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> call : calls) {
                statuses.add(call.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(200, 401);
        }
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens")
                        .query(Integer.class)
                        .single())
                .isEqualTo(2);
    }

    @Test
    void expiredRefresh_returns401() {
        String token = issue();
        clock.advance(Duration.ofDays(14).plusSeconds(1));
        expectError(refresh(token), 401, "ER-001-005");
    }

    @Test
    void unknownOrMissingToken_returns401() {
        expectError(refresh("garbage"), 401, "401");
        http.post()
                .uri("/api/v1/auth/refresh")
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header("X-Requested-With", "vendora")
                .exchange()
                .expectStatus()
                .isUnauthorized();
    }

    @Test
    void customerToken_isNotAcceptedOnStaffEndpoint() {
        long customer = TestDataFactory.customer(jdbc, shop, "0811111111");
        String token = refreshTokens.issue(
                new CurrentPrincipal(PrincipalType.CUSTOMER, customer, "CUSTOMER", shop, 0), null, null);
        expectError(refresh(token), 401, "401");
    }

    @Test
    void refresh_withoutOriginOrXRequestedWith_rejected() {
        String token = issue();
        http.post()
                .uri("/api/v1/auth/refresh")
                .header(HttpHeaders.COOKIE, "rt=" + token)
                .header("X-Requested-With", "vendora")
                .exchange()
                .expectStatus()
                .isForbidden();
        http.post()
                .uri("/api/v1/auth/refresh")
                .header(HttpHeaders.COOKIE, "rt=" + token)
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .exchange()
                .expectStatus()
                .isForbidden();
        refresh(token).expectStatus().isOk();
    }

    @Test
    void nativeClient_usesBodyTokenAndGetsNewOneInBody() {
        http.post()
                .uri("/api/v1/auth/refresh")
                .header("X-Client", "native")
                .body(Map.of("refreshToken", issue()))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.data.refreshToken")
                .isNotEmpty();
    }

    // An XSS must not be able to turn the HttpOnly cookie into a readable token.
    @Test
    void cookieRefreshWithNativeHeader_neverExposesTokenInBody() {
        http.post()
                .uri("/api/v1/auth/refresh")
                .header("X-Client", "native")
                .header(HttpHeaders.COOKIE, "rt=" + issue())
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .header("X-Requested-With", "vendora")
                .exchange()
                .expectBody()
                .jsonPath("$.data.refreshToken")
                .doesNotExist();
    }

    @Test
    void refresh_disabledUser_rejected() {
        String token = issue();
        jdbc.sql("UPDATE users SET status = 'DISABLED'").update();
        expectError(refresh(token), 403, "ER-001-003");
        assertThat(row(token).get("revoked_at")).isNotNull();
        jdbc.sql("UPDATE users SET status = 'ACTIVE'").update();
        refresh(token).expectStatus().isUnauthorized();
    }

    @Test
    void refresh_suspendedCompany_rejected() {
        String token = issue();
        jdbc.sql("UPDATE companies SET status = 'SUSPENDED'").update();
        expectError(refresh(token), 403, "ER-002-004");
    }

    @Test
    void logout_revokesAndClearsCookie() {
        String token = issue();
        var headers = http.post()
                .uri("/api/v1/auth/logout")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.staffToken(owner))
                .header(HttpHeaders.COOKIE, "rt=" + token)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .returnResult()
                .getResponseHeaders();
        assertThat(headers.getFirst(HttpHeaders.SET_COOKIE)).startsWith("rt=;").contains("Max-Age=0");
        assertThat(row(token).get("revoked_at")).isNotNull();
        expectError(refresh(token), 401, "401");
        assertThat(tokenVersion()).isZero();
        assertThat(jdbc.sql("SELECT action FROM audit_logs").query(String.class).list())
                .containsExactly("LOGOUT");
    }

    @Test
    void logout_cannotRevokeAnotherUsersToken() {
        String token = issue();
        long other = TestDataFactory.staff(jdbc, shop, "emp@a.test", "EMPLOYEE");
        http.post()
                .uri("/api/v1/auth/logout")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.staffToken(other))
                .header(HttpHeaders.COOKIE, "rt=" + token)
                .exchange()
                .expectStatus()
                .isOk();
        assertThat(row(token).get("revoked_at")).isNull();
    }

    // The browser may log out with a cookie that another tab has already rotated.
    @Test
    void logout_withRotatedToken_revokesTheWholeFamily() {
        String first = issue();
        String second = cookie(refresh(first).expectBody().returnResult());
        http.post()
                .uri("/api/v1/auth/logout")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.staffToken(owner))
                .header(HttpHeaders.COOKIE, "rt=" + first)
                .exchange()
                .expectStatus()
                .isOk();
        assertThat(row(second).get("revoked_at")).isNotNull();
        assertThat(tokenVersion()).isZero();
    }

    // A login updates the account row first; a replayed token must wait for that row, not lock around it.
    @Test
    void tokenReplay_duringLogin_doesNotDeadlock() throws Exception {
        String first = issue();
        refresh(first).expectStatus().isOk();
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<?>[] replay = new Future<?>[1];
            String login = tx.execute(status -> {
                CurrentPrincipal principal = auth.staff(owner);
                jdbc.sql("UPDATE users SET last_login_at = now() WHERE id = :id")
                        .param("id", owner)
                        .update();
                replay[0] = pool.submit(() -> refreshTokens.rotate(first, PrincipalType.STAFF, null, null));
                awaitBlockedQuery();
                return refreshTokens.issue(principal, null, null);
            });
            assertThat(login).isNotBlank();
            assertThatThrownBy(() -> replay[0].get()).hasCauseInstanceOf(BusinessException.class);
        }
    }

    // A stolen token refreshed at the very moment of a password reset must die with the others.
    @Test
    void revokeAll_duringRotation_alsoKillsTheNewToken() throws Exception {
        String stolen = issue();
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<?>[] revoke = new Future<?>[1];
            String next = tx.execute(status -> {
                String raw = refreshTokens
                        .rotate(stolen, PrincipalType.STAFF, null, null)
                        .newRawToken();
                revoke[0] =
                        pool.submit(() -> tx.executeWithoutResult(s -> revoker.revokeAll(PrincipalType.STAFF, owner)));
                awaitBlockedQuery();
                return raw;
            });
            revoke[0].get();
            assertThat(row(next).get("revoked_at")).isNotNull();
        }
    }

    // The retention job locks expired tokens; a password change must neither wait for them nor deadlock with it.
    @Test
    void revokeAll_doesNotTouchExpiredTokens() throws Exception {
        String expired = issue();
        clock.advance(Duration.ofDays(14));
        String live = issue();
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            tx.executeWithoutResult(status -> {
                jdbc.sql("SELECT id FROM refresh_tokens WHERE token_hash = :hash FOR UPDATE")
                        .param("hash", TokenHasher.sha256Hex(expired))
                        .query(Long.class)
                        .single();
                Future<?> revoke =
                        pool.submit(() -> tx.executeWithoutResult(s -> revoker.revokeAll(PrincipalType.STAFF, owner)));
                assertThatCode(() -> revoke.get(10, TimeUnit.SECONDS)).doesNotThrowAnyException();
            });
        }
        assertThat(row(live).get("revoked_at")).isNotNull();
        assertThat(row(expired).get("revoked_at")).isNull();
        expectError(refresh(expired), 401, "ER-001-005");
    }

    // The refresh arrived before the token expired but had to wait for a password reset that ended after it.
    @Test
    void tokenExpiringWhileRefreshWaitsForRevokeAll_isRejected() throws Exception {
        String token = issue();
        clock.advance(Duration.ofDays(14).minusSeconds(1));
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<?>[] refresh = new Future<?>[1];
            tx.executeWithoutResult(status -> {
                jdbc.sql("SELECT id FROM users WHERE id = :id FOR UPDATE")
                        .param("id", owner)
                        .query(Long.class)
                        .single();
                refresh[0] = pool.submit(() -> refreshTokens.rotate(token, PrincipalType.STAFF, null, null));
                awaitBlockedQuery();
                clock.advance(Duration.ofSeconds(2));
                revoker.revokeAll(PrincipalType.STAFF, owner);
            });
            assertThatThrownBy(() -> refresh[0].get()).hasCauseInstanceOf(BusinessException.class);
        }
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens")
                        .query(Integer.class)
                        .single())
                .isEqualTo(1);
    }

    // The old password was checked just before the reset was committed.
    @Test
    void issue_withOutdatedTokenVersion_isRefused() {
        CurrentPrincipal before = auth.staff(owner);
        tx.executeWithoutResult(s -> revoker.revokeAll(PrincipalType.STAFF, owner));
        assertThatThrownBy(() -> refreshTokens.issue(before, null, null)).isInstanceOf(BusinessException.class);
    }

    private void awaitBlockedQuery() {
        for (int i = 0; i < 100; i++) {
            // Inside a transaction the activity view is frozen at its first read.
            jdbc.sql("SELECT pg_stat_clear_snapshot()").query((rs, n) -> "").list();
            if (jdbc.sql("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'")
                            .query(Integer.class)
                            .single()
                    > 0) {
                return;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
        throw new IllegalStateException("The other session never had to wait");
    }

    private String issue() {
        return refreshTokens.issue(auth.staff(owner), "203.0.113.9", "JUnit");
    }

    private RestTestClient.ResponseSpec refresh(String token) {
        return http.post()
                .uri("/api/v1/auth/refresh")
                .header(HttpHeaders.COOKIE, "rt=" + token)
                .header(HttpHeaders.ORIGIN, ORIGIN)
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
        return jdbc.sql("SELECT token_version FROM users WHERE id = :id")
                .param("id", owner)
                .query(Integer.class)
                .single();
    }

    private Map<String, Object> row(String raw) {
        return jdbc.sql("SELECT * FROM refresh_tokens WHERE token_hash = :hash")
                .param("hash", TokenHasher.sha256Hex(raw))
                .query()
                .singleRow();
    }

    private static String cookie(EntityExchangeResult<byte[]> result) {
        String header = result.getResponseHeaders().getFirst(HttpHeaders.SET_COOKIE);
        return header.substring(3, header.indexOf(';'));
    }

    private static void expectError(RestTestClient.ResponseSpec response, int status, String code) {
        response.expectStatus()
                .isEqualTo(status)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo(code);
    }
}
