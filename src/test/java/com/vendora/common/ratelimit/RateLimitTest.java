package com.vendora.common.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vendora.common.error.ServiceUnavailableException;
import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.AuthHelper;
import com.vendora.support.DeadRedis;
import com.vendora.support.TestDataFactory;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.client.RestTestClient;

class RateLimitTest extends AbstractIntegrationTest {

    @Autowired
    AuthHelper auth;

    @Autowired
    LettuceConnectionFactory redisFactory;

    @Test
    void eleventhCallWithinMinute_returns429WithRetryAfter() {
        for (int i = 0; i < 10; i++) {
            limited("203.0.113.1").expectStatus().isOk();
        }
        clock.advance(Duration.ofSeconds(20));
        limited("203.0.113.1")
                .expectStatus()
                .isEqualTo(429)
                .expectHeader()
                .valueEquals(HttpHeaders.RETRY_AFTER, "40")
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-000-007")
                .jsonPath("$.data.retryAfterSeconds")
                .isEqualTo(40);
    }

    @Test
    void differentIps_haveSeparateBuckets() {
        for (int i = 0; i < 11; i++) {
            limited("203.0.113.1");
        }
        limited("203.0.113.1").expectStatus().isEqualTo(429);
        limited("203.0.113.2").expectStatus().isOk();
    }

    // The proxy appends the real peer last; anything the client put before it must not create a new bucket.
    @Test
    void untrustedForwardedFor_isIgnored() {
        for (int i = 0; i < 10; i++) {
            limited("10.9.9." + i + ", 203.0.113.1").expectStatus().isOk();
        }
        limited("10.9.9.200, 203.0.113.1").expectStatus().isEqualTo(429);
    }

    @Test
    void bucketRefillsAfterWindow() {
        for (int i = 0; i < 10; i++) {
            limited("203.0.113.1");
        }
        limited("203.0.113.1").expectStatus().isEqualTo(429);
        clock.advance(Duration.ofSeconds(60));
        limited("203.0.113.1").expectStatus().isOk();
    }

    @Test
    void emailRule_ignoresCaseAndSpaces_andIp() {
        email("Owner@Shop.test", "203.0.113.1").expectStatus().isOk();
        email("owner@shop.test ", "203.0.113.2").expectStatus().isOk();
        email("OWNER@SHOP.TEST", "203.0.113.3").expectStatus().isOk();
        email("owner@shop.test", "203.0.113.4").expectStatus().isEqualTo(429);
        email("other@shop.test", "203.0.113.4").expectStatus().isOk();
    }

    @Test
    void slugRule_countsPerShop() {
        for (int i = 0; i < 10; i++) {
            slug("shop-a").expectStatus().isOk();
        }
        slug("shop-a").expectStatus().isEqualTo(429);
        slug("shop-b").expectStatus().isOk();
    }

    // The shop resolver strips spaces, so the bucket must too.
    @Test
    void slugRule_ignoresSpacesAndCase() {
        for (int i = 0; i < 10; i++) {
            slug("shop-a").expectStatus().isOk();
        }
        http.get()
                .uri(java.net.URI.create("http://localhost:" + port + "/api/v1/__test/limited-slug/%20%20Shop-A"))
                .exchange()
                .expectStatus()
                .isEqualTo(429);
    }

    @Test
    void adminRoutes_areLimitedPerUserWithoutAnnotation() {
        long shop = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        String first = auth.staffToken(TestDataFactory.staff(jdbc, shop, "a@a.test", "ADMIN_COMPANY"));
        String second = auth.staffToken(TestDataFactory.staff(jdbc, shop, "b@a.test", "EMPLOYEE"));
        for (int i = 0; i < 300; i++) {
            admin(first).expectStatus().isOk();
        }
        admin(first).expectStatus().isEqualTo(429);
        admin(second).expectStatus().isOk();
    }

    @Test
    void bucketKeysExpire() {
        limited("203.0.113.1");
        assertThat(redis.getExpire("rl:STAFF_LOGIN:203.0.113.1")).isPositive();
    }

    @Test
    void redisDown_readsPass_butLoginIsRefused() {
        LettuceConnectionFactory dead = DeadRedis.connectionFactory();
        try (RateLimitService service = new RateLimitService(dead, clock)) {
            for (int i = 0; i < 20; i++) {
                assertThatCode(() -> service.consume(RateLimitRule.PUBLIC_GET, "203.0.113.1"))
                        .doesNotThrowAnyException();
                assertThatThrownBy(() -> service.consume(RateLimitRule.STAFF_LOGIN, "203.0.113.1"))
                        .isInstanceOf(ServiceUnavailableException.class);
            }
        } finally {
            dead.destroy();
        }
    }

    @Test
    void closedRedisConnection_isReopened() {
        LettuceConnectionFactory factory = new LettuceConnectionFactory(redisFactory.getStandaloneConfiguration());
        factory.afterPropertiesSet();
        factory.start();
        try (RateLimitService service = new RateLimitService(factory, clock)) {
            service.consume(RateLimitRule.STAFF_LOGIN, "203.0.113.1");
            factory.stop();
            factory.start();
            assertThatCode(() -> service.consume(RateLimitRule.STAFF_LOGIN, "203.0.113.1"))
                    .doesNotThrowAnyException();
        } finally {
            factory.destroy();
        }
    }

    private RestTestClient.ResponseSpec limited(String forwardedFor) {
        return http.get()
                .uri("/api/v1/__test/limited")
                .header("X-Forwarded-For", forwardedFor)
                .exchange();
    }

    private RestTestClient.ResponseSpec slug(String slug) {
        return http.get().uri("/api/v1/__test/limited-slug/" + slug).exchange();
    }

    private RestTestClient.ResponseSpec email(String email, String ip) {
        return http.post()
                .uri("/api/v1/__test/limited-email")
                .header("X-Forwarded-For", ip)
                .body(Map.of("email", email))
                .exchange();
    }

    private RestTestClient.ResponseSpec admin(String token) {
        return http.get()
                .uri("/api/v1/admin/__test/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange();
    }
}
