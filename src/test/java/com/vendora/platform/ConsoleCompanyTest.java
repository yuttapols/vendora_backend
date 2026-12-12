package com.vendora.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.common.notification.OutboxWorker;
import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.AuthHelper;
import com.vendora.support.CapturingEmailSender;
import com.vendora.support.TestDataFactory;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.client.RestTestClient;

class ConsoleCompanyTest extends AbstractIntegrationTest {

    @Autowired
    AuthHelper auth;

    @Autowired
    OutboxWorker outbox;

    @Autowired
    CapturingEmailSender mail;

    String root;
    long coffee;
    long somtam;

    @BeforeEach
    void data() {
        mail.reset();
        root = auth.superAdminToken(TestDataFactory.superAdmin(jdbc, "root@vendora.test"));
        coffee = TestDataFactory.company(jdbc, "coffee-house", "RETAIL_QUEUE");
        somtam = TestDataFactory.company(jdbc, "baan-somtam", "DINE_IN_TABLE");
        TestDataFactory.staff(jdbc, coffee, "owner@coffee.test", "ADMIN_COMPANY");
        jdbc.sql("UPDATE companies SET name = 'Baan Somtam', status = 'SUSPENDED' WHERE id = :id")
                .param("id", somtam)
                .update();
    }

    @Test
    void list_filtersByStatusTypeAndQuery() {
        Map<?, ?> all = data(call(HttpMethod.GET, "/companies", null));
        assertThat(all.get("totalItems")).isEqualTo(2);
        assertThat(all.get("page")).isEqualTo(0);
        List<?> items = (List<?>) all.get("items");
        assertThat(items.toString()).contains("owner@coffee.test");
        assertThat(rows("/companies?status=SUSPENDED")).containsExactly("baan-somtam");
        assertThat(rows("/companies?shopType=RETAIL_QUEUE")).containsExactly("coffee-house");
        assertThat(rows("/companies?q=somt")).containsExactly("baan-somtam");
        assertThat(rows("/companies?q=coffee")).containsExactly("coffee-house");
        assertThat(rows("/companies?size=1&page=1")).hasSize(1);
        expectError(call(HttpMethod.GET, "/companies?status=GONE", null), 400, "ER-000-001");
        expectError(call(HttpMethod.GET, "/companies?size=500", null), 400, "ER-000-001");
    }

    @Test
    void list_queryWithSqlMetacharacters_isSafe() {
        assertThat(rows("/companies?q=%25' OR 1=1 --")).isEmpty();
        assertThat(rows("/companies?q=%25")).isEmpty();
        assertThat(rows("/companies?q=_")).isEmpty();
    }

    @Test
    void detail_includesStaffWithoutSecrets() {
        Map<?, ?> detail = data(call(HttpMethod.GET, "/companies/" + coffee, null));
        assertThat(((Map<?, ?>) detail.get("company")).get("slug")).isEqualTo("coffee-house");
        assertThat(detail.get("staff").toString()).contains("owner@coffee.test").doesNotContain("password", "noop");
        expectError(call(HttpMethod.GET, "/companies/999999", null), 404, "ER-000-004");
    }

    @Test
    void create_skipsVerifyAndInvitesOwner() {
        Map<?, ?> created = data(call(
                HttpMethod.POST,
                "/companies",
                Map.of(
                        "shopName", "Noodle Bar",
                        "slug", "Noodle-Bar",
                        "shopType", "DINE_IN_TABLE",
                        "locale", "en",
                        "ownerEmail", "boss@noodle.test",
                        "ownerFullName", "Boss")));
        assertThat(created.get("slug")).isEqualTo("noodle-bar");
        assertThat(count("companies WHERE slug = 'noodle-bar' AND status = 'ACTIVE' AND theme_preset = 'sunset'"))
                .isEqualTo(1);
        assertThat(count("business_hours b JOIN companies c ON c.id = b.company_id WHERE c.slug = 'noodle-bar'"))
                .isEqualTo(7);
        assertThat(count("users WHERE email = 'boss@noodle.test' AND role = 'ADMIN_COMPANY' AND status = 'INVITED'"))
                .isEqualTo(1);
        assertThat(outbox.runOnce()).isEqualTo(1);
        assertThat(mail.sent().getFirst().html()).contains("accept-invite", "Noodle Bar");
    }

    @Test
    void create_ownerEmailTaken_rollsBackShop() {
        expectError(
                call(
                        HttpMethod.POST,
                        "/companies",
                        Map.of(
                                "shopName", "X",
                                "slug", "x-shop",
                                "shopType", "RETAIL_QUEUE",
                                "locale", "th",
                                "ownerEmail", "OWNER@coffee.test",
                                "ownerFullName", "X")),
                409,
                "ER-001-010");
        assertThat(count("companies WHERE slug = 'x-shop'")).isZero();
    }

    @Test
    void BR_C4_suspend_staffBlockedAndStorefrontClosed() {
        String staff = auth.staffToken(TestDataFactory.staff(jdbc, coffee, "emp@coffee.test", "ADMIN_COMPANY"));
        adminCall(staff).expectStatus().isOk();
        call(HttpMethod.POST, "/companies/" + coffee + "/suspend", Map.of("reason", "Unpaid invoice"))
                .expectStatus()
                .isOk();
        expectError(adminCall(staff), 403, "ER-002-004");
        http.get()
                .uri("/api/v1/public/shops/coffee-house")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.data.closedReason")
                .isEqualTo("SUSPENDED");
        assertThat(count("companies WHERE id = " + coffee + " AND suspended_reason = 'Unpaid invoice'"))
                .isEqualTo(1);
        expectError(
                call(HttpMethod.POST, "/companies/" + coffee + "/suspend", Map.of("reason", " ")), 400, "ER-000-001");
    }

    @Test
    void activate_restoresAccess() {
        String staff = auth.staffToken(TestDataFactory.staff(jdbc, somtam, "emp@somtam.test", "ADMIN_COMPANY"));
        expectError(adminCall(staff), 403, "ER-002-004");
        call(HttpMethod.POST, "/companies/" + somtam + "/activate", null)
                .expectStatus()
                .isOk();
        adminCall(staff).expectStatus().isOk();
        assertThat(count("companies WHERE id = " + somtam + " AND status = 'ACTIVE' AND suspended_reason IS NULL"))
                .isEqualTo(1);
    }

    @Test
    void patch_updatesProfile() {
        call(HttpMethod.PATCH, "/companies/" + coffee, Map.of("name", "Coffee House 2", "phone", "0899999999"))
                .expectStatus()
                .isOk();
        assertThat(count("companies WHERE name = 'Coffee House 2' AND phone = '0899999999' AND slug = 'coffee-house'"))
                .isEqualTo(1);
        expectError(call(HttpMethod.PATCH, "/companies/" + coffee, Map.of("phone", "12")), 400, "ER-000-001");
    }

    @Test
    void BR_C3_changeShopType_onlyWithoutOrders() {
        call(HttpMethod.PATCH, "/companies/" + coffee, Map.of("shopType", "DINE_IN_TABLE"))
                .expectStatus()
                .isOk();
        assertThat(count("companies WHERE id = " + coffee + " AND shop_type = 'DINE_IN_TABLE'"))
                .isEqualTo(1);
        long bill = jdbc.sql("""
                        INSERT INTO bills (company_id, public_token, bill_type) VALUES (:cid, 'bill-1', 'QUEUE')
                        RETURNING id
                        """).param("cid", coffee).query(Long.class).single();
        jdbc.sql("""
                        INSERT INTO orders (company_id, bill_id, public_token, channel, business_date, queue_no,
                                            subtotal_satang)
                        VALUES (:cid, :bill, 'order-1', 'QUEUE', DATE '2026-12-14', 'A001', 0)
                        """).param("cid", coffee).param("bill", bill).update();
        expectError(
                call(HttpMethod.PATCH, "/companies/" + coffee, Map.of("shopType", "RETAIL_QUEUE")), 409, "ER-006-003");
    }

    @Test
    void ownerReset_sendsResetEmailToAdminCompany() {
        call(HttpMethod.POST, "/companies/" + coffee + "/owner/reset-password", null)
                .expectStatus()
                .isOk();
        assertThat(outbox.runOnce()).isEqualTo(1);
        assertThat(mail.sent().getFirst().to()).isEqualTo("owner@coffee.test");
        assertThat(mail.sent().getFirst().html()).contains("reset-password?token=");
    }

    @Test
    void everyConsoleWrite_writesAuditWithSuperAdminActor() {
        call(HttpMethod.POST, "/companies/" + coffee + "/suspend", Map.of("reason", "r"))
                .expectStatus()
                .isOk();
        call(HttpMethod.POST, "/companies/" + coffee + "/activate", null)
                .expectStatus()
                .isOk();
        call(HttpMethod.PATCH, "/companies/" + coffee, Map.of("name", "Renamed"))
                .expectStatus()
                .isOk();
        call(HttpMethod.POST, "/companies/" + coffee + "/owner/reset-password", null)
                .expectStatus()
                .isOk();
        call(
                        HttpMethod.POST,
                        "/companies",
                        new HashMap<>(Map.of(
                                "shopName", "New",
                                "slug", "new-shop",
                                "shopType", "RETAIL_QUEUE",
                                "locale", "th",
                                "ownerEmail", "boss@new.test",
                                "ownerFullName", "Boss")))
                .expectStatus()
                .isOk();
        List<String> actions = jdbc.sql("SELECT action FROM audit_logs WHERE actor_type = 'SUPER_ADMIN' ORDER BY id")
                .query(String.class)
                .list();
        assertThat(actions)
                .contains(
                        "COMPANY_SUSPENDED",
                        "COMPANY_ACTIVATED",
                        "COMPANY_UPDATED",
                        "OWNER_RESET_SENT",
                        "COMPANY_CREATED",
                        "STAFF_INVITED");
        assertThat(count("audit_logs WHERE actor_type <> 'SUPER_ADMIN'")).isZero();
    }

    @Test
    void adminCompanyToken_onConsole_403() {
        String owner = auth.staffToken(TestDataFactory.staff(jdbc, coffee, "admin2@coffee.test", "ADMIN_COMPANY"));
        http.get()
                .uri("/api/v1/console/companies")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner)
                .exchange()
                .expectStatus()
                .isForbidden();
        http.get().uri("/api/v1/console/companies").exchange().expectStatus().isUnauthorized();
    }

    private RestTestClient.ResponseSpec adminCall(String token) {
        return http.get()
                .uri("/api/v1/admin/staff")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange();
    }

    private List<Object> rows(String path) {
        List<Object> slugs = new java.util.ArrayList<>();
        for (Object row : (List<?>) data(call(HttpMethod.GET, path, null)).get("items")) {
            slugs.add(((Map<?, ?>) row).get("slug"));
        }
        return slugs;
    }

    private RestTestClient.ResponseSpec call(HttpMethod method, String path, Object body) {
        var request =
                http.method(method).uri("/api/v1/console" + path).header(HttpHeaders.AUTHORIZATION, "Bearer " + root);
        return body == null ? request.exchange() : request.body(body).exchange();
    }

    private static Map<?, ?> data(RestTestClient.ResponseSpec response) {
        return (Map<?, ?>) response.expectStatus()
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
