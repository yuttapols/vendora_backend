package com.vendora.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.CatalogTestSupport;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.client.RestTestClient;

class StockAdjustTest extends CatalogTestSupport {

    long cakes;
    long cake;

    @BeforeEach
    void product() {
        cakes = category(shopA, "Cakes");
        cake = trackedProduct(shopA, cakes, "Cheesecake", 10);
    }

    static Map<String, Object> restock(int qty) {
        return Map.of("type", "RESTOCK", "quantity", qty);
    }

    static Map<String, Object> adjust(int qty, String note) {
        Map<String, Object> body = new HashMap<>();
        body.put("type", "ADJUST");
        body.put("quantity", qty);
        body.put("note", note);
        return body;
    }

    private RestTestClient.ResponseSpec post(String token, long product, Map<String, Object> body) {
        return call(HttpMethod.POST, token, "/admin/stock/" + product + "/adjust", body);
    }

    private int stock(long product) {
        return jdbc.sql("SELECT stock_qty FROM products WHERE id = :id")
                .param("id", product)
                .query(Integer.class)
                .single();
    }

    @Test
    void BR_S5_restock_writesMovementInSameChange() {
        Map<String, Object> r =
                data(post(ownerA, cake, Map.of("type", "RESTOCK", "quantity", 5, "note", "  delivery ")));
        assertThat(r)
                .containsEntry("productId", (int) cake)
                .containsEntry("stockQty", 15)
                .containsEntry("lowStock", false)
                .containsEntry("soldOut", false)
                .containsKey("movementId");
        Map<String, Object> mv =
                jdbc.sql("SELECT * FROM stock_movements").query().singleRow();
        assertThat(mv)
                .containsEntry("product_id", cake)
                .containsEntry("qty_change", 5)
                .containsEntry("qty_after", 15)
                .containsEntry("reason", "RESTOCK")
                .containsEntry("note", "delivery")
                .containsEntry("created_by_user_id", ownerAId)
                .containsEntry("company_id", shopA);
        assertThat(((Number) r.get("movementId")).longValue()).isEqualTo(mv.get("id"));
        assertThat(count("products WHERE version = 1")).isEqualTo(1);
    }

    @Test
    void BR_S6_restockQuantityRules() {
        expectError(post(ownerA, cake, restock(0)), 400, "ER-000-001");
        expectError(post(ownerA, cake, restock(-3)), 400, "ER-000-001");
        expectError(post(ownerA, cake, restock(100_001)), 400, "ER-000-001");
        expectError(post(ownerA, cake, Map.of("type", "STEAL", "quantity", 1)), 400, "ER-000-001");
        expectError(post(ownerA, cake, Map.of("type", "RESTOCK")), 400, "ER-000-001");
        expectError(
                post(ownerA, cake, Map.of("type", "RESTOCK", "quantity", 1, "note", "x".repeat(201))),
                400,
                "ER-000-001");
        assertThat(count("stock_movements")).isZero();
    }

    @Test
    void BR_S6_adjustNeedsNote_andNonZero() {
        expectError(post(ownerA, cake, adjust(-1, null)), 400, "ER-000-001");
        expectError(post(ownerA, cake, adjust(-1, "   ")), 400, "ER-000-001");
        expectError(post(ownerA, cake, adjust(0, "x")), 400, "ER-000-001");
        expectError(post(ownerA, cake, adjust(-100_001, "x")), 400, "ER-000-001");
        expectError(post(ownerA, cake, adjust(-1, "bad\u0000note")), 400, "ER-000-001");
        Map<String, Object> r = data(post(ownerA, cake, adjust(-3, "dropped")));
        assertThat(r).containsEntry("stockQty", 7);
        assertThat(count("stock_movements WHERE reason = 'ADJUST' AND qty_change = -3 AND note = 'dropped'"))
                .isEqualTo(1);
    }

    @Test
    void BR_S6_neverNegative_orAboveOneMillion() {
        post(ownerA, cake, adjust(-11, "too many"))
                .expectStatus()
                .isEqualTo(409)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-003-008")
                .jsonPath("$.data.stockQty")
                .isEqualTo(10)
                .jsonPath("$.displayMessage")
                .value(m -> assertThat(String.valueOf(m)).contains("10"));
        jdbc.sql("UPDATE products SET stock_qty = 999990 WHERE id = :id")
                .param("id", cake)
                .update();
        expectError(post(ownerA, cake, restock(11)), 409, "ER-003-008");
        assertThat(stock(cake)).isEqualTo(999990);
        assertThat(count("stock_movements")).isZero();
    }

    @Test
    void BR_S7_S8_lowStockAndSoldOut_inResponse_andMenuOnlyWhenSoldOutFlips() {
        Map<String, Object> low = data(post(ownerA, cake, adjust(-6, "count")));
        assertThat(low)
                .containsEntry("stockQty", 4)
                .containsEntry("lowStock", true)
                .containsEntry("soldOut", false);
        assertThat(menuVersion(shopA)).isEqualTo("0");
        Map<String, Object> out = data(post(ownerA, cake, adjust(-4, "count")));
        assertThat(out).containsEntry("stockQty", 0).containsEntry("soldOut", true);
        assertThat(menuVersion(shopA)).isEqualTo("1");
        data(post(ownerA, cake, restock(2)));
        assertThat(menuVersion(shopA)).isEqualTo("2");
        data(post(ownerA, cake, restock(2)));
        assertThat(menuVersion(shopA)).isEqualTo("2");
    }

    @Test
    void BR_S1_untrackedProduct_stockNotTracked() {
        long latte = product(shopA, cakes, "Latte");
        expectError(post(ownerA, latte, restock(5)), 409, "ER-003-007");
        assertThat(count("stock_movements")).isZero();
    }

    // BR-S1: stock belongs to the product; options of the product do not change it.
    @Test
    void BR_S1_productWithOptions_hasOneStock() {
        long group = jdbc.sql(
                        "INSERT INTO option_groups (company_id, product_id, name) VALUES (:cid, :pid, 'Size') RETURNING id")
                .param("cid", shopA)
                .param("pid", cake)
                .query(Long.class)
                .single();
        jdbc.sql("INSERT INTO options (company_id, option_group_id, name) VALUES (:cid, :gid, 'Big')")
                .param("cid", shopA)
                .param("gid", group)
                .update();
        assertThat(data(post(ownerA, cake, restock(1)))).containsEntry("stockQty", 11);
        assertThat(jdbc.sql("SELECT column_name FROM information_schema.columns WHERE table_name = 'options'")
                        .query(String.class)
                        .list())
                .noneMatch(c -> c.contains("stock"));
    }

    @Test
    void productOfOtherShopOrDeleted_notFound() {
        long ofB = trackedProduct(shopB, category(shopB, "B"), "B", 5);
        expectError(post(ownerA, ofB, restock(1)), 404, "ER-000-004");
        assertThat(stock(ofB)).isEqualTo(5);
        jdbc.sql("UPDATE products SET deleted_at = now() WHERE id = :id")
                .param("id", cake)
                .update();
        expectError(post(ownerA, cake, restock(1)), 404, "ER-000-004");
        assertThat(count("stock_movements")).isZero();
    }

    // BR-S5: when the movement cannot be written, the stock change is rolled back too.
    @Test
    void BR_S5_movementInsertFails_stockUnchanged() {
        jdbc.sql("""
                CREATE OR REPLACE FUNCTION test_fail_movement() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'movement insert failed on purpose'; END $$""").update();
        jdbc.sql("CREATE TRIGGER test_fail_movement BEFORE INSERT ON stock_movements"
                        + " FOR EACH ROW EXECUTE FUNCTION test_fail_movement()")
                .update();
        try {
            post(ownerA, cake, restock(5)).expectStatus().is5xxServerError();
        } finally {
            jdbc.sql("DROP TRIGGER test_fail_movement ON stock_movements").update();
            jdbc.sql("DROP FUNCTION test_fail_movement()").update();
        }
        assertThat(stock(cake)).isEqualTo(10);
        assertThat(count("products WHERE version = 0")).isEqualTo(1);
    }

    // 20 requests take 1 each from a stock of 10: exactly 10 win, none goes below zero.
    @Test
    void concurrentAdjust_neverOversells() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            calls.add(CompletableFuture.supplyAsync(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return post(ownerA, cake, adjust(-1, "sold at counter"))
                        .expectBody(String.class)
                        .returnResult()
                        .getStatus()
                        .value();
            }));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (var c : calls) {
            statuses.add(c.get());
        }
        assertThat(statuses).filteredOn(s -> s == 200).hasSize(10);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(10);
        assertThat(stock(cake)).isZero();
        assertThat(count("stock_movements")).isEqualTo(10);
        assertThat(jdbc.sql("SELECT min(qty_after) FROM stock_movements")
                        .query(Integer.class)
                        .single())
                .isZero();
    }

    @Test
    void employee_onlyWhenShopAllows_readFromDbEveryTime() {
        expectError(post(employeeA, cake, restock(1)), 403, "ER-001-014");
        ok(call(HttpMethod.PUT, ownerA, "/admin/settings/ordering", Map.of("employeeCanAdjustStock", true)));
        assertThat(data(post(employeeA, cake, restock(1)))).containsEntry("stockQty", 11);
        assertThat(count("stock_movements WHERE created_by_user_id = " + employeeAId))
                .isEqualTo(1);
        ok(call(HttpMethod.PUT, ownerA, "/admin/settings/ordering", Map.of("employeeCanAdjustStock", false)));
        expectError(post(employeeA, cake, restock(1)), 403, "ER-001-014");
    }

    @Test
    void orderingSettings_ownerOnly_audited() {
        assertThat(data(call(HttpMethod.GET, ownerA, "/admin/settings/ordering", null)))
                .containsEntry("employeeCanAdjustStock", false);
        assertThat(data(call(
                        HttpMethod.PUT, ownerA, "/admin/settings/ordering", Map.of("employeeCanAdjustStock", true))))
                .containsEntry("employeeCanAdjustStock", true);
        assertThat(count("audit_logs WHERE action = 'SETTINGS_UPDATED' AND detail->>'section' = 'ordering'"))
                .isEqualTo(1);
        call(HttpMethod.GET, employeeA, "/admin/settings/ordering", null)
                .expectStatus()
                .isForbidden();
        call(HttpMethod.PUT, employeeA, "/admin/settings/ordering", Map.of("employeeCanAdjustStock", true))
                .expectStatus()
                .isForbidden();
        expectError(call(HttpMethod.PUT, ownerA, "/admin/settings/ordering", Map.of()), 400, "ER-000-001");
        assertThat(jdbc.sql("SELECT employee_can_adjust_stock FROM companies WHERE id = :id")
                        .param("id", shopB)
                        .query(Boolean.class)
                        .single())
                .isFalse();
    }

    @Test
    void stockList_trackedLiveOnly_lowOnly_search() {
        trackedProduct(shopA, cakes, "Brownie", 2);
        long gone = trackedProduct(shopA, cakes, "Gone", 1);
        jdbc.sql("UPDATE products SET deleted_at = now() WHERE id = :id")
                .param("id", gone)
                .update();
        product(shopA, cakes, "Untracked");
        trackedProduct(shopB, category(shopB, "B"), "Brownie of B", 1);

        Map<String, Object> page = data(call(HttpMethod.GET, employeeA, "/admin/stock", null));
        assertThat(page).containsEntry("totalItems", 2);
        assertThat(items(page)).extracting(i -> i.get("name")).containsExactly("Brownie", "Cheesecake");
        assertThat(items(page).getFirst())
                .containsEntry("stockQty", 2)
                .containsEntry("lowStock", true)
                .containsEntry("soldOut", false)
                .containsEntry("categoryId", (int) cakes)
                .containsKeys("productId", "available", "lowStockThreshold");

        Map<String, Object> low = data(call(HttpMethod.GET, ownerA, "/admin/stock?lowOnly=true&size=1", null));
        assertThat(low).containsEntry("totalItems", 1);
        assertThat(items(data(call(HttpMethod.GET, ownerA, "/admin/stock?q=cheese", null))))
                .extracting(i -> i.get("name"))
                .containsExactly("Cheesecake");
        expectError(call(HttpMethod.GET, ownerA, "/admin/stock?size=101", null), 400, "ER-000-001");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(Map<String, Object> page) {
        return (List<Map<String, Object>>) page.get("items");
    }
}
