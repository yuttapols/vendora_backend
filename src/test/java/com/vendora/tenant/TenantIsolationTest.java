package com.vendora.tenant;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.AuthHelper;
import com.vendora.support.TestDataFactory;
import com.vendora.tenant.TenantEndpointMatrix.Expect;
import com.vendora.tenant.TenantEndpointMatrix.Probe;
import com.vendora.tenant.TenantEndpointMatrix.Shops;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

class TenantIsolationTest extends AbstractIntegrationTest {

    static final String SECRET_OF_B = "ONLY-SHOP-B";

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    @Autowired
    AuthHelper auth;

    static Set<String> rows() {
        return TenantEndpointMatrix.ROWS.keySet();
    }

    @Test
    void everyAdminAndCustomerEndpointIsInMatrix() {
        Set<String> actual = new TreeSet<>();
        mappings.getHandlerMethods()
                .forEach((info, handler) -> info.getPatternValues().stream()
                        .filter(p -> p.startsWith("/api/v1/admin/") || p.startsWith("/api/v1/customer/"))
                        .filter(p -> !p.contains("__test"))
                        .forEach(p -> info.getMethodsCondition().getMethods().forEach(m -> actual.add(m + " " + p))));
        assertThat(actual).isNotEmpty().isEqualTo(rows());
    }

    @ParameterizedTest
    @MethodSource("rows")
    void shopAcannotReachShopB(String key) {
        Probe probe = TenantEndpointMatrix.ROWS.get(key);
        Shops shops = shops();
        Map<String, String> before = rowsOf(shops.b());
        var request = http.method(probe.method())
                .uri(probe.path(), probe.pathVars().apply(shops))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(probe, shops));
        Object payload = probe.body().apply(shops);
        var response =
                payload == null ? request.exchange() : request.body(payload).exchange();
        int expected = switch (probe.expect()) {
            case SELF_SCOPED, SELF_SCOPED_NO_AUDIT -> 200;
            case NOT_FOUND -> 404;
            case FORBIDDEN -> 403;
        };
        String body = response.expectStatus()
                .isEqualTo(expected)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        assertThat(body).doesNotContain(SECRET_OF_B);
        assertThat(rowsOf(shops.b())).as("rows of shop B").isEqualTo(before);
        if (probe.expect() == Expect.SELF_SCOPED && !"GET".equals(probe.method().name())) {
            assertThat(count("audit_logs WHERE company_id = " + shops.a())).isPositive();
        }
    }

    private String token(Probe probe, Shops shops) {
        return switch (probe.caller()) {
            case STAFF_A -> auth.staffToken(shops.ownerA());
            case CUSTOMER_A -> auth.customerToken(shops.customerA(), shops.a());
        };
    }

    private Shops shops() {
        long a = shop("shop-a");
        long b = shop("shop-b");
        jdbc.sql("UPDATE companies SET is_published = FALSE WHERE id = :a")
                .param("a", a)
                .update();
        jdbc.sql("UPDATE companies SET name = :s, address = :s, theme_primary_hex = '#BBBBBB' WHERE id = :b")
                .param("s", SECRET_OF_B)
                .param("b", b)
                .update();
        TestDataFactory.customer(jdbc, b, "0811111111");
        jdbc.sql("UPDATE company_payment_settings SET promptpay_account_name = :s WHERE company_id = :b")
                .param("s", SECRET_OF_B)
                .param("b", b)
                .update();
        long categoryA = insertId("INSERT INTO categories (company_id, name) VALUES (:cid, 'Mine') RETURNING id", a);
        long categoryB = insertId(
                "INSERT INTO categories (company_id, name) VALUES (:cid, '" + SECRET_OF_B + "') RETURNING id", b);
        long productB = insertId(
                "INSERT INTO products (company_id, category_id, name, sku, price_satang, track_stock, stock_qty)"
                        + " SELECT company_id, id, '" + SECRET_OF_B + "', 'SECRET-B', 100, TRUE, 7 FROM categories"
                        + " WHERE company_id = :cid RETURNING id",
                b);
        jdbc.sql("INSERT INTO stock_movements (company_id, product_id, qty_change, qty_after, reason, note)"
                        + " VALUES (:cid, :pid, 7, 7, 'RESTOCK', :s)")
                .param("cid", b)
                .param("pid", productB)
                .param("s", SECRET_OF_B)
                .update();
        return new Shops(
                a,
                b,
                TestDataFactory.staff(jdbc, a, "owner@a.test", "ADMIN_COMPANY"),
                TestDataFactory.staff(jdbc, b, "owner@b.test", "ADMIN_COMPANY"),
                TestDataFactory.customer(jdbc, a, "0811111111"),
                categoryA,
                categoryB,
                productB);
    }

    private long insertId(String sql, long companyId) {
        return jdbc.sql(sql).param("cid", companyId).query(Long.class).single();
    }

    private long shop(String slug) {
        long id = TestDataFactory.company(jdbc, slug, "RETAIL_QUEUE");
        TestDataFactory.shopDefaults(jdbc, id);
        return id;
    }

    // Every row that belongs to the shop, in every table.
    private Map<String, String> rowsOf(long companyId) {
        List<String> tables = jdbc.sql("""
                        SELECT c.table_name FROM information_schema.columns c
                        JOIN information_schema.tables t USING (table_schema, table_name)
                        WHERE c.table_schema = 'public' AND c.column_name = 'company_id' AND t.table_type = 'BASE TABLE'
                        """).query(String.class).list();
        Map<String, String> rows = new TreeMap<>();
        for (String table : tables) {
            rows.put(table, snapshot(table, "company_id", companyId));
        }
        rows.put("companies", snapshot("companies", "id", companyId));
        return rows;
    }

    private String snapshot(String table, String column, long companyId) {
        return jdbc.sql("SELECT coalesce(string_agg(t::text, '|' ORDER BY t::text), '') FROM " + table + " t WHERE "
                        + column + " = :id")
                .param("id", companyId)
                .query(String.class)
                .single();
    }

    private long count(String fromWhere) {
        return jdbc.sql("SELECT count(*) FROM " + fromWhere).query(Long.class).single();
    }
}
