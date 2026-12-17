package com.vendora.tenant;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.AuthHelper;
import com.vendora.support.TestDataFactory;
import com.vendora.tenant.TenantEndpointMatrix.Expect;
import com.vendora.tenant.TenantEndpointMatrix.Probe;
import com.vendora.tenant.TenantEndpointMatrix.Shops;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

class TenantIsolationTest extends AbstractIntegrationTest {

    static final String SECRET_OF_B = "ONLY-SHOP-B";
    static final String QR_TOKEN_OF_B = "q".repeat(43);
    static final String BILL_TOKEN_OF_B = "b".repeat(32);
    static final String ORDER_TOKEN_OF_B = "o".repeat(32);

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    @Autowired
    AuthHelper auth;

    static Set<String> rows() {
        return TenantEndpointMatrix.ROWS.keySet();
    }

    static Set<String> tokenRows() {
        return TenantEndpointMatrix.TOKEN_ROWS.keySet();
    }

    @Test
    void everyAdminAndCustomerEndpointIsInMatrix() {
        assertThat(endpoints(p -> p.startsWith("/api/v1/admin/") || p.startsWith("/api/v1/customer/")))
                .isNotEmpty()
                .isEqualTo(rows());
    }

    @Test
    void everyPublicEndpointWithTokenIsInMatrix() {
        assertThat(endpoints(p -> p.startsWith("/api/v1/public/") && p.contains("Token}")))
                .isNotEmpty()
                .isEqualTo(tokenRows());
    }

    private Set<String> endpoints(Predicate<String> path) {
        Set<String> found = new TreeSet<>();
        mappings.getHandlerMethods()
                .forEach((info, handler) -> info.getPatternValues().stream()
                        .filter(path)
                        .filter(p -> !p.contains("__test"))
                        .forEach(p -> info.getMethodsCondition().getMethods().forEach(m -> found.add(m + " " + p))));
        return found;
    }

    @ParameterizedTest
    @MethodSource("tokenRows")
    void tokenOfShopBisUnknownInShopA(String key) {
        Shops shops = shops("DINE_IN_TABLE");
        // Open for orders, so the only reason left for a 404 is the token.
        jdbc.sql("UPDATE companies SET is_published = TRUE WHERE id = :a")
                .param("a", shops.a())
                .update();
        jdbc.sql("UPDATE business_hours SET open_time = '00:00', close_time = '23:59:59' WHERE company_id = :a")
                .param("a", shops.a())
                .update();
        Map<String, String> before = rowsOf(shops.b());
        String[] methodAndPath = key.split(" ");
        var request = http.method(HttpMethod.valueOf(methodAndPath[0]))
                .uri(
                        methodAndPath[1],
                        Map.of(
                                "slug", "shop-a",
                                "qrToken", QR_TOKEN_OF_B,
                                "billToken", BILL_TOKEN_OF_B,
                                "orderToken", ORDER_TOKEN_OF_B,
                                "paymentId", 1))
                .header(HttpHeaders.ORIGIN, "https://vendora.test")
                .header("X-Requested-With", "vendora")
                .header("Idempotency-Key", UUID.randomUUID().toString());
        Object payload = TenantEndpointMatrix.TOKEN_ROWS.get(key);
        String body = (payload == null
                        ? request.exchange()
                        : request.body(payload).exchange())
                .expectStatus()
                .isNotFound()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        assertThat(body).doesNotContain(SECRET_OF_B);
        assertThat(rowsOf(shops.b())).as("rows of shop B").isEqualTo(before);
    }

    @ParameterizedTest
    @MethodSource("rows")
    void shopAcannotReachShopB(String key) throws Exception {
        Probe probe = TenantEndpointMatrix.ROWS.get(key);
        // Only a dine-in shop has tables; the others would answer "capability not enabled".
        Shops shops = shops(probe.path().startsWith("/api/v1/admin/tables") ? "DINE_IN_TABLE" : "RETAIL_QUEUE");
        Map<String, String> before = rowsOf(shops.b());
        if (probe.expect() == Expect.STREAM) {
            assertThat(firstEvent(probe, shops)).contains("ready").doesNotContain(SECRET_OF_B);
            assertThat(rowsOf(shops.b())).as("rows of shop B").isEqualTo(before);
            return;
        }
        var request = http.method(probe.method())
                .uri(probe.path(), probe.pathVars().apply(shops))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(probe, shops))
                // Required by the cash and transfer endpoints of a bill; ignored by the others.
                .header("Idempotency-Key", UUID.randomUUID().toString());
        Object payload = probe.body().apply(shops);
        var response =
                payload == null ? request.exchange() : request.body(payload).exchange();
        int expected = switch (probe.expect()) {
            case SELF_SCOPED, SELF_SCOPED_NO_AUDIT -> 200;
            case NOT_FOUND -> 404;
            case FORBIDDEN -> 403;
            case STREAM -> throw new IllegalStateException("Read by firstEvent");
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

    // RestTestClient reads the whole body, which an event stream never ends, so the JDK client reads the status, the
    // headers and the first chunk (the "ready" event), then hangs up.
    private String firstEvent(Probe probe, Shops shops) throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + probe.path()))
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(probe, shops))
                    .header(HttpHeaders.ACCEPT, "text/event-stream")
                    .timeout(Duration.ofSeconds(10))
                    .build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.headers().firstValue(HttpHeaders.CONTENT_TYPE))
                        .hasValueSatisfying(type -> assertThat(type).startsWith("text/event-stream"));
                byte[] chunk = new byte[512];
                int read = body.read(chunk);
                return new String(chunk, 0, Math.max(read, 0), StandardCharsets.UTF_8);
            }
        } finally {
            client.shutdownNow();
        }
    }

    private String token(Probe probe, Shops shops) {
        return switch (probe.caller()) {
            case STAFF_A -> auth.staffToken(shops.ownerA());
            case CUSTOMER_A -> auth.customerToken(shops.customerA(), shops.a());
        };
    }

    private Shops shops(String typeOfA) {
        long a = shop("shop-a", typeOfA);
        long b = shop("shop-b", "RETAIL_QUEUE");
        jdbc.sql("UPDATE companies SET is_published = FALSE WHERE id = :a")
                .param("a", a)
                .update();
        jdbc.sql("UPDATE companies SET name = :s, address = :s, theme_primary_hex = '#BBBBBB' WHERE id = :b")
                .param("s", SECRET_OF_B)
                .param("b", b)
                .update();
        long customerB = TestDataFactory.customer(jdbc, b, "0811111111");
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
        long tableB = insertId(
                "INSERT INTO dining_tables (company_id, name, qr_token) VALUES (:cid, '" + SECRET_OF_B + "', '"
                        + QR_TOKEN_OF_B + "') RETURNING id",
                b);
        long billB = insertId(
                "INSERT INTO bills (company_id, public_token, bill_type, subtotal_satang, total_satang)"
                        + " VALUES (:cid, '" + BILL_TOKEN_OF_B + "', 'QUEUE', 100, 100) RETURNING id",
                b);
        long orderB = insertId(
                "INSERT INTO orders (company_id, bill_id, public_token, channel, queue_no, business_date, guest_name,"
                        + " subtotal_satang) SELECT company_id, id, '" + ORDER_TOKEN_OF_B
                        + "', 'QUEUE', 'A001', CURRENT_DATE, '" + SECRET_OF_B
                        + "', 100 FROM bills WHERE company_id = :cid RETURNING id",
                b);
        long slipB = insertId(
                "INSERT INTO images (company_id, kind, public_id, type, asset_folder, version, format, bytes, width,"
                        + " height, created_by_type) VALUES (:cid, 'SLIP', 'vendora/test/private/' || :cid || '/slip-b',"
                        + " 'authenticated', 'vendora/test/private/' || :cid || '/slips', 1, 'png', 1, 1, 1, 'GUEST')"
                        + " RETURNING id",
                b);
        long paymentB = jdbc.sql("INSERT INTO payments (company_id, bill_id, method, amount_satang, slip_image_id,"
                        + " slip_uploaded_at, created_by_type) VALUES (:cid, :bill, 'PROMPTPAY', 100, :slip, now(),"
                        + " 'GUEST') RETURNING id")
                .param("cid", b)
                .param("bill", billB)
                .param("slip", slipB)
                .query(Long.class)
                .single();
        // Review I5-S M1: a real receipt of shop B, so RC1 (billB) and RC2 (receiptB) have a row of B to leak. The app
        // role may INSERT receipts (not UPDATE or DELETE them).
        long receiptB = jdbc.sql("INSERT INTO receipts (company_id, bill_id, payment_id, receipt_no, snapshot)"
                        + " VALUES (:cid, :bill, :payment, '2026-000001', CAST(:snapshot AS jsonb)) RETURNING id")
                .param("cid", b)
                .param("bill", billB)
                .param("payment", paymentB)
                .param("snapshot", "{\"v\":1,\"shop\":{\"name\":\"" + SECRET_OF_B + "\"}}")
                .query(Long.class)
                .single();
        return new Shops(
                a,
                b,
                TestDataFactory.staff(jdbc, a, "owner@a.test", "ADMIN_COMPANY"),
                TestDataFactory.staff(jdbc, b, "owner@b.test", "ADMIN_COMPANY"),
                TestDataFactory.customer(jdbc, a, "0811111111"),
                categoryA,
                categoryB,
                productB,
                tableB,
                billB,
                orderB,
                paymentB,
                receiptB,
                customerB);
    }

    private long insertId(String sql, long companyId) {
        return jdbc.sql(sql).param("cid", companyId).query(Long.class).single();
    }

    private long shop(String slug, String type) {
        long id = TestDataFactory.company(jdbc, slug, type);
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
