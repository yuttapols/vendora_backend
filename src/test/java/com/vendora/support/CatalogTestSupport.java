package com.vendora.support;

import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.client.RestTestClient;

// Two shops (A with an owner and an employee, B with an owner) and SQL helpers for catalog rows.
public abstract class CatalogTestSupport extends AbstractIntegrationTest {

    @Autowired
    protected AuthHelper auth;

    protected long shopA;
    protected long shopB;
    protected long ownerAId;
    protected long employeeAId;
    protected String ownerA;
    protected String employeeA;
    protected String ownerB;

    @BeforeEach
    void catalogShops() {
        shopA = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        shopB = TestDataFactory.company(jdbc, "shop-b", "RETAIL_QUEUE");
        ownerAId = TestDataFactory.staff(jdbc, shopA, "owner@a.test", "ADMIN_COMPANY");
        employeeAId = TestDataFactory.staff(jdbc, shopA, "staff@a.test", "EMPLOYEE");
        ownerA = auth.staffToken(ownerAId);
        employeeA = auth.staffToken(employeeAId);
        ownerB = auth.staffToken(TestDataFactory.staff(jdbc, shopB, "owner@b.test", "ADMIN_COMPANY"));
        // A missing menu version starts from the clock (fix-plan-B §4.3); starting both shops at 0 lets tests
        // count bumps exactly.
        redis.opsForValue().set("c:" + shopA + ":menu:ver", "0", java.time.Duration.ofHours(24));
        redis.opsForValue().set("c:" + shopB + ":menu:ver", "0", java.time.Duration.ofHours(24));
    }

    protected long category(long shop, String name) {
        return jdbc.sql("""
                        INSERT INTO categories (company_id, name, sort_order)
                        VALUES (:cid, :name, (SELECT coalesce(max(sort_order), 0) + 1 FROM categories WHERE company_id = :cid))
                        RETURNING id""")
                .param("cid", shop)
                .param("name", name)
                .query(Long.class)
                .single();
    }

    protected long product(long shop, long category, String name) {
        return jdbc.sql("""
                        INSERT INTO products (company_id, category_id, name, price_satang)
                        VALUES (:cid, :cat, :name, 5000) RETURNING id""")
                .param("cid", shop)
                .param("cat", category)
                .param("name", name)
                .query(Long.class)
                .single();
    }

    protected long trackedProduct(long shop, long category, String name, int stock) {
        long id = product(shop, category, name);
        jdbc.sql("UPDATE products SET track_stock = TRUE, stock_qty = :qty WHERE id = :id")
                .param("qty", stock)
                .param("id", id)
                .update();
        return id;
    }

    protected RestTestClient.ResponseSpec call(HttpMethod method, String token, String path, Object body) {
        var request = http.method(method).uri("/api/v1" + path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        return body == null ? request.exchange() : request.body(body).exchange();
    }

    @SuppressWarnings("unchecked")
    protected static Map<String, Object> ok(RestTestClient.ResponseSpec response) {
        return (Map<String, Object>) response.expectStatus()
                .isOk()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody();
    }

    @SuppressWarnings("unchecked")
    protected static Map<String, Object> data(RestTestClient.ResponseSpec response) {
        return (Map<String, Object>) ok(response).get("data");
    }

    protected static void expectError(RestTestClient.ResponseSpec response, int status, String code) {
        response.expectStatus()
                .isEqualTo(status)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo(code);
    }

    protected long count(String fromWhere) {
        return jdbc.sql("SELECT count(*) FROM " + fromWhere).query(Long.class).single();
    }

    protected String menuVersion(long shop) {
        return redis.opsForValue().get("c:" + shop + ":menu:ver");
    }
}
