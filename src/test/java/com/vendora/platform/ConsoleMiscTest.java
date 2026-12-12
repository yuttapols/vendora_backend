package com.vendora.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.common.notification.OutboxWorker;
import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.AuthHelper;
import com.vendora.support.CapturingEmailSender;
import com.vendora.support.TestDataFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.client.RestTestClient;

class ConsoleMiscTest extends AbstractIntegrationTest {

    @Autowired
    AuthHelper auth;

    @Autowired
    OutboxWorker outbox;

    @Autowired
    CapturingEmailSender mail;

    long rootId;
    String root;

    @BeforeEach
    void data() {
        mail.reset();
        rootId = TestDataFactory.superAdmin(jdbc, "root@vendora.test");
        root = auth.superAdminToken(rootId);
    }

    @Test
    void createSuperAdmin_sendsInvite() {
        call(HttpMethod.POST, "/users", Map.of("email", "ops@vendora.test", "fullName", "Ops"))
                .expectStatus()
                .isOk();
        assertThat(count("users WHERE email = 'ops@vendora.test' AND role = 'SUPER_ADMIN' AND status = 'INVITED'"
                        + " AND company_id IS NULL"))
                .isEqualTo(1);
        assertThat(outbox.runOnce()).isEqualTo(1);
        assertThat(mail.sent().getFirst().html()).contains("accept-invite?token=");
        List<?> users = (List<?>) data(call(HttpMethod.GET, "/users", null));
        assertThat(users.toString())
                .contains("root@vendora.test", "ops@vendora.test")
                .doesNotContain("password");
        expectError(
                call(HttpMethod.POST, "/users", Map.of("email", "ROOT@vendora.test", "fullName", "X")),
                409,
                "ER-001-010");
    }

    @Test
    void invitedSuperAdmin_acceptsAndOpensTheConsole() {
        call(HttpMethod.POST, "/users", Map.of("email", "ops@vendora.test", "fullName", "Ops"))
                .expectStatus()
                .isOk();
        outbox.runOnce();
        var link = java.util.regex.Pattern.compile("accept-invite\\?token=([A-Za-z0-9_-]+)")
                .matcher(mail.sent().getFirst().html());
        assertThat(link.find()).isTrue();
        Map<?, ?> session = (Map<?, ?>) data(http.post()
                .uri("/api/v1/auth/accept-invite")
                .body(Map.of("token", link.group(1), "fullName", "Ops Team", "password", "Console2026q"))
                .exchange()
                .expectStatus()
                .isOk());
        http.get()
                .uri("/api/v1/console/dashboard")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + session.get("accessToken"))
                .exchange()
                .expectStatus()
                .isOk();
    }

    @Test
    void cannotDisableSelf() {
        expectError(call(HttpMethod.PATCH, "/users/" + rootId, Map.of("status", "DISABLED")), 400, "ER-000-001");
        assertThat(count("users WHERE status = 'ACTIVE'")).isEqualTo(1);
    }

    @Test
    void disableOtherSuperAdmin_endsItsSessions() {
        long otherId = TestDataFactory.superAdmin(jdbc, "other@vendora.test");
        String other = auth.superAdminToken(otherId);
        call(HttpMethod.PATCH, "/users/" + otherId, Map.of("status", "DISABLED"))
                .expectStatus()
                .isOk();
        http.get()
                .uri("/api/v1/console/users")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + other)
                .exchange()
                .expectStatus()
                .isUnauthorized();
        long shop = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        long staff = TestDataFactory.staff(jdbc, shop, "owner@a.test", "ADMIN_COMPANY");
        expectError(call(HttpMethod.PATCH, "/users/" + staff, Map.of("status", "DISABLED")), 404, "ER-000-004");
    }

    @Test
    void auditLogs_cursorPagination_stableOrder() {
        for (int i = 0; i < 120; i++) {
            jdbc.sql("""
                            INSERT INTO audit_logs (actor_type, action, entity_type, entity_id, created_at)
                            VALUES ('SYSTEM', 'LOGIN_SUCCESS', 'USER', :i, TIMESTAMPTZ '2026-12-14 10:00:00+07')
                            """).param("i", i).update();
        }
        List<Object> ids = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            Map<?, ?> page = (Map<?, ?>)
                    data(call(HttpMethod.GET, "/audit-logs" + (cursor == null ? "" : "?cursor=" + cursor), null));
            List<?> items = (List<?>) page.get("items");
            assertThat(items.size()).isLessThanOrEqualTo(50);
            items.forEach(item -> ids.add(((Map<?, ?>) item).get("id")));
            cursor = (String) page.get("nextCursor");
            pages++;
        } while (cursor != null);
        assertThat(pages).isEqualTo(3);
        assertThat(ids).hasSize(120).doesNotHaveDuplicates();
        assertThat(((Number) ids.getFirst()).longValue()).isGreaterThan(((Number) ids.getLast()).longValue());
        expectError(call(HttpMethod.GET, "/audit-logs?cursor=not-a-cursor", null), 400, "ER-000-001");
    }

    @Test
    void auditLogs_filterByCompanyAndAction() {
        long a = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        long b = TestDataFactory.company(jdbc, "shop-b", "RETAIL_QUEUE");
        insertAudit(a, "COMPANY_SUSPENDED", "2026-12-10T00:00:00Z");
        insertAudit(a, "SETTINGS_UPDATED", "2026-12-11T00:00:00Z");
        insertAudit(b, "COMPANY_SUSPENDED", "2026-12-12T00:00:00Z");
        assertThat(items("/audit-logs?companyId=" + a)).hasSize(2);
        assertThat(items("/audit-logs?companyId=" + a + "&action=COMPANY_SUSPENDED"))
                .hasSize(1);
        assertThat(items("/audit-logs?action=COMPANY_SUSPENDED&from=2026-12-11T00:00:00Z"))
                .hasSize(1);
        assertThat(items("/audit-logs?to=2026-12-11T00:00:00Z")).hasSize(1);
        Map<?, ?> first = (Map<?, ?>) items("/audit-logs?companyId=" + b).getFirst();
        assertThat(first.get("detail")).isEqualTo(Map.of("reason", "test"));
        assertThat(first.get("ip")).isEqualTo("10.0.0.1");
    }

    @Test
    void dashboard_countsByStatusAndType() {
        TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        TestDataFactory.company(jdbc, "shop-b", "DINE_IN_TABLE");
        long old = TestDataFactory.company(jdbc, "shop-c", "DINE_IN_TABLE");
        jdbc.sql("UPDATE companies SET status = 'SUSPENDED', created_at = :old WHERE id = :id")
                .param("old", java.time.OffsetDateTime.parse("2026-01-01T00:00:00Z"))
                .param("id", old)
                .update();
        insertOutbox("DEAD");
        Map<?, ?> dash = (Map<?, ?>) data(call(HttpMethod.GET, "/dashboard", null));
        assertThat(dash.get("byStatus")).isEqualTo(Map.of("ACTIVE", 2, "SUSPENDED", 1));
        assertThat(dash.get("byShopType")).isEqualTo(Map.of("RETAIL_QUEUE", 1, "DINE_IN_TABLE", 2));
        assertThat(dash.get("newLast7Days")).isEqualTo(2);
        assertThat(dash.get("todaySalesSatang")).isEqualTo(0);
        assertThat(dash.get("outboxDead")).isEqualTo(1);
    }

    @Test
    void system_reportsOutboxStats() {
        insertOutbox("DEAD");
        insertOutbox("PENDING");
        insertOutbox("PENDING");
        Map<?, ?> system = (Map<?, ?>) data(call(HttpMethod.GET, "/system", null));
        assertThat(system.get("dbStatus")).isEqualTo("UP");
        assertThat(system.get("redisStatus")).isEqualTo("UP");
        assertThat(((Number) system.get("dbSizeBytes")).longValue()).isPositive();
        assertThat(system.get("outboxByStatus")).isEqualTo(Map.of("DEAD", 1, "PENDING", 2));
        assertThat(system.get("sseConnections")).isEqualTo(0);
    }

    @Test
    void outboxRetry_movesDeadToPending() {
        long dead = insertOutbox("DEAD");
        call(HttpMethod.POST, "/outbox/" + dead + "/retry", null).expectStatus().isOk();
        assertThat(count("notification_outbox WHERE id = " + dead + " AND status = 'PENDING' AND attempts = 0"))
                .isEqualTo(1);
        expectError(call(HttpMethod.POST, "/outbox/" + dead + "/retry", null), 400, "ER-000-001");
        expectError(call(HttpMethod.POST, "/outbox/999999/retry", null), 404, "ER-000-004");
    }

    @Test
    void staffToken_onConsole_403() {
        long shop = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        String owner = auth.staffToken(TestDataFactory.staff(jdbc, shop, "owner@a.test", "ADMIN_COMPANY"));
        for (String path : List.of("/users", "/audit-logs", "/dashboard", "/system")) {
            http.get()
                    .uri("/api/v1/console" + path)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner)
                    .exchange()
                    .expectStatus()
                    .isForbidden();
        }
    }

    private void insertAudit(long companyId, String action, String at) {
        jdbc.sql("""
                        INSERT INTO audit_logs (company_id, actor_type, action, detail, ip, created_at)
                        VALUES (:cid, 'SUPER_ADMIN', :action, '{"reason":"test"}', '10.0.0.1', :at)
                        """)
                .param("cid", companyId)
                .param("action", action)
                .param("at", java.time.OffsetDateTime.parse(at))
                .update();
    }

    private long insertOutbox(String status) {
        return jdbc.sql("""
                        INSERT INTO notification_outbox (template, recipient, payload, status, attempts)
                        VALUES ('INVITE', 'x@y.test', '{}', :status, 5) RETURNING id
                        """).param("status", status).query(Long.class).single();
    }

    private List<?> items(String path) {
        return (List<?>) ((Map<?, ?>) data(call(HttpMethod.GET, path, null))).get("items");
    }

    private RestTestClient.ResponseSpec call(HttpMethod method, String path, Object body) {
        var request =
                http.method(method).uri("/api/v1/console" + path).header(HttpHeaders.AUTHORIZATION, "Bearer " + root);
        return body == null ? request.exchange() : request.body(body).exchange();
    }

    private static Object data(RestTestClient.ResponseSpec response) {
        return response.expectStatus()
                .isOk()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody()
                .get("data");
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
