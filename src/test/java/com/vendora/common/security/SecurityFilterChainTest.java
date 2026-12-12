package com.vendora.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.AuthHelper;
import com.vendora.support.TestDataFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class SecurityFilterChainTest extends AbstractIntegrationTest {

    @Autowired
    AuthHelper auth;

    @Autowired
    TokenVersionCache tokenVersions;

    @Autowired
    PlatformTransactionManager txManager;

    long shopA;
    long shopB;
    long adminA;
    long employeeA;

    @BeforeEach
    void data() {
        shopA = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        shopB = TestDataFactory.company(jdbc, "shop-b", "DINE_IN_TABLE");
        adminA = TestDataFactory.staff(jdbc, shopA, "owner@a.test", "ADMIN_COMPANY");
        employeeA = TestDataFactory.staff(jdbc, shopA, "emp@a.test", "EMPLOYEE");
    }

    @Test
    void noToken_onAdminRoute_returns401System() {
        http.get()
                .uri("/api/v1/admin/__test/me")
                .exchange()
                .expectStatus()
                .isUnauthorized()
                .expectBody()
                .jsonPath("$.status")
                .isEqualTo("E")
                .jsonPath("$.errorCode")
                .isEqualTo("401")
                .jsonPath("$.requestId")
                .isNotEmpty();
    }

    @Test
    void garbageToken_returns401System() {
        http.get()
                .uri("/api/v1/admin/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer nope")
                .exchange()
                .expectStatus()
                .isUnauthorized()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("401");
    }

    @Test
    void expiredToken_returnsTokenExpired() {
        String token = auth.staffToken(adminA);
        clock.advance(java.time.Duration.ofMinutes(16));
        http.get()
                .uri("/api/v1/admin/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus()
                .isUnauthorized()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-001-005");
    }

    @Test
    void staffToken_onAdminRoute_setsTenantFromCid() {
        http.get()
                .uri("/api/v1/admin/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.staffToken(adminA))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.data.principalId")
                .isEqualTo((int) adminA)
                .jsonPath("$.data.tenant")
                .isEqualTo((int) shopA);
    }

    @Test
    void employeeToken_onConsoleRoute_returns403() {
        http.get()
                .uri("/api/v1/console/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.staffToken(employeeA))
                .exchange()
                .expectStatus()
                .isForbidden()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("403");
    }

    @Test
    void superAdminToken_onConsoleRoute_ok_andOnAdminRoute_403() {
        String token = auth.superAdminToken(TestDataFactory.superAdmin(jdbc, "root@vendora.test"));
        http.get()
                .uri("/api/v1/console/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus()
                .isOk();
        http.get()
                .uri("/api/v1/admin/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus()
                .isForbidden();
    }

    @Test
    void customerToken_onAdminRoute_returns403() {
        long customer = TestDataFactory.customer(jdbc, shopA, "0811111111");
        http.get()
                .uri("/api/v1/admin/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.customerToken(customer, shopA))
                .exchange()
                .expectStatus()
                .isForbidden();
    }

    @Test
    void tokenVersionBumped_oldAccessTokenRejected() {
        String token = auth.staffToken(adminA);
        http.get()
                .uri("/api/v1/admin/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus()
                .isOk();
        tokenVersions.bump(PrincipalType.STAFF, adminA);
        http.get()
                .uri("/api/v1/admin/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus()
                .isUnauthorized()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("401");
    }

    @Test
    void BR_C6_suspendedCompany_staffGets403Suspended() {
        jdbc.sql("UPDATE companies SET status = 'SUSPENDED' WHERE id = :id")
                .param("id", shopA)
                .update();
        redis.delete("c:" + shopA + ":status");
        http.get()
                .uri("/api/v1/admin/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + auth.staffToken(adminA))
                .exchange()
                .expectStatus()
                .isForbidden()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-002-004")
                .jsonPath("$.displayMessage")
                .isNotEmpty();
    }

    @Test
    void suspensionTakesEffectWithinCacheTtl() {
        String token = auth.staffToken(adminA);
        http.get()
                .uri("/api/v1/admin/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus()
                .isOk();
        assertThat(redis.getExpire("c:" + shopA + ":status")).isBetween(1L, 60L);
        jdbc.sql("UPDATE companies SET status = 'SUSPENDED' WHERE id = :id")
                .param("id", shopA)
                .update();
        http.get()
                .uri("/api/v1/admin/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus()
                .isOk();
        redis.delete("c:" + shopA + ":status");
        http.get()
                .uri("/api/v1/admin/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus()
                .isForbidden()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-002-004");
    }

    @Test
    void customerTokenOfShopA_onShopBCustomerRoute_returnsTenantMismatch() {
        long customer = TestDataFactory.customer(jdbc, shopA, "0811111111");
        String token = auth.customerToken(customer, shopA);
        http.get()
                .uri("/api/v1/customer/shops/shop-b/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus()
                .isForbidden()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-001-013");
        http.get()
                .uri("/api/v1/customer/shops/shop-a/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.data.tenant")
                .isEqualTo((int) shopA);
    }

    @Test
    void publicShopRoute_setsTenantFromSlug_andUnknownSlugIs404() {
        http.get()
                .uri("/api/v1/public/shops/shop-b/__test/tenant")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.data.tenant")
                .isEqualTo((int) shopB);
        http.get()
                .uri("/api/v1/public/shops/no-such-shop/__test/tenant")
                .exchange()
                .expectStatus()
                .isNotFound()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-000-004");
    }

    @Test
    void tokenVersionCacheMiss_readsBumpedValueFromDb() {
        String token = auth.staffToken(adminA);
        tokenVersions.bump(PrincipalType.STAFF, adminA);
        redis.delete("tv:STAFF:" + adminA);
        http.get()
                .uri("/api/v1/admin/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus()
                .isUnauthorized();
    }

    @Test
    void unknownRouteWithoutToken_returns401() {
        http.get().uri("/api/v1/nope").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void bumpInRolledBackTransaction_leavesCacheUntouched() {
        assertThat(tokenVersions.current(PrincipalType.STAFF, adminA)).isZero();
        new TransactionTemplate(txManager).executeWithoutResult(tx -> {
            tokenVersions.bump(PrincipalType.STAFF, adminA);
            tx.setRollbackOnly();
        });
        assertThat(tokenVersions.current(PrincipalType.STAFF, adminA)).isZero();
    }
}
