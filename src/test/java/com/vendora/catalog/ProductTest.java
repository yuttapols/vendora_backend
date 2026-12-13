package com.vendora.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.CatalogTestSupport;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class ProductTest extends CatalogTestSupport {

    static final String BASE = "/admin/catalog/products";

    long coffee;
    long tea;

    @BeforeEach
    void categories() {
        coffee = category(shopA, "Coffee");
        tea = category(shopA, "Tea");
    }

    private Map<String, Object> request(String name) {
        Map<String, Object> body = new HashMap<>();
        body.put("categoryId", coffee);
        body.put("name", name);
        body.put("priceSatang", 6500);
        return body;
    }

    private Map<String, Object> create(Map<String, Object> body) {
        return data(call(HttpMethod.POST, ownerA, BASE, body));
    }

    @Test
    void BR_P1_create_withDefaults() {
        Map<String, Object> body = request("  Iced latte ");
        body.put("nameEn", "");
        body.put("sku", "LAT-01");
        body.put("stockQty", 99);
        Map<String, Object> p = create(body);
        assertThat(p)
                .containsEntry("name", "Iced latte")
                .containsEntry("categoryId", (int) coffee)
                .containsEntry("priceSatang", 6500)
                .containsEntry("sku", "LAT-01")
                .containsEntry("available", true)
                .containsEntry("trackStock", false)
                .containsEntry("stockQty", 0)
                .containsEntry("lowStockThreshold", 5)
                .containsEntry("lowStock", false)
                .containsEntry("soldOut", false)
                .containsEntry("sortOrder", 0)
                .containsEntry("version", 0)
                .containsKey("updatedAt")
                .doesNotContainKey("nameEn")
                .doesNotContainKey("companyId");
        assertThat(menuVersion(shopA)).isEqualTo("1");
    }

    @Test
    void BR_S7_S8_trackedNewProduct_isLowAndSoldOut() {
        Map<String, Object> body = request("Cake");
        body.put("trackStock", true);
        assertThat(create(body)).containsEntry("lowStock", true).containsEntry("soldOut", true);
    }

    @Test
    void BR_P1_priceAndNameLimits() {
        Map<String, Object> body = request("Latte");
        body.put("priceSatang", 10_000_000);
        create(body);
        body.put("priceSatang", 10_000_001);
        expectError(call(HttpMethod.POST, ownerA, BASE, body), 400, "ER-000-001");
        body.put("priceSatang", -1);
        expectError(call(HttpMethod.POST, ownerA, BASE, body), 400, "ER-000-001");
        body.put("priceSatang", 0);
        body.put("name", "x".repeat(101));
        expectError(call(HttpMethod.POST, ownerA, BASE, body), 400, "ER-000-001");
        body.put("name", " ");
        expectError(call(HttpMethod.POST, ownerA, BASE, body), 400, "ER-000-001");
        body.put("name", "Bad\u0007name");
        expectError(call(HttpMethod.POST, ownerA, BASE, body), 400, "ER-000-001");
        body.put("name", "Ok");
        body.put("sku", "has space");
        expectError(call(HttpMethod.POST, ownerA, BASE, body), 400, "ER-000-001");
        body.put("sku", null);
        body.put("lowStockThreshold", 100_001);
        expectError(call(HttpMethod.POST, ownerA, BASE, body), 400, "ER-000-001");
        body.put("lowStockThreshold", 5);
        body.put("description", "x".repeat(501));
        expectError(call(HttpMethod.POST, ownerA, BASE, body), 400, "ER-000-001");
        body.remove("description");
        body.remove("categoryId");
        expectError(call(HttpMethod.POST, ownerA, BASE, body), 400, "ER-000-001");
    }

    @Test
    void create_inCategoryOfOtherShopOrDeleted_notFound() {
        Map<String, Object> body = request("Latte");
        body.put("categoryId", category(shopB, "B"));
        expectError(call(HttpMethod.POST, ownerA, BASE, body), 404, "ER-000-004");
        jdbc.sql("UPDATE categories SET deleted_at = now() WHERE id = :id")
                .param("id", tea)
                .update();
        body.put("categoryId", tea);
        expectError(call(HttpMethod.POST, ownerA, BASE, body), 404, "ER-000-004");
        assertThat(count("products")).isZero();
    }

    @Test
    void sku_duplicateInShop_conflict_reusableAfterDelete_andFreeAcrossShops() {
        Map<String, Object> body = request("Latte");
        body.put("sku", "LAT");
        long id = ((Number) create(body).get("id")).longValue();
        expectError(call(HttpMethod.POST, ownerA, BASE, body), 409, "ER-003-003");
        ok(call(HttpMethod.DELETE, ownerA, BASE + "/" + id, null));
        create(body);
        long catB = category(shopB, "B");
        body.put("categoryId", catB);
        call(HttpMethod.POST, ownerB, BASE, body).expectStatus().isOk();
    }

    @Test
    void get_returnsDetail_otherShopOrDeleted_notFound() {
        long id = product(shopA, coffee, "Latte");
        assertThat(data(call(HttpMethod.GET, employeeA, BASE + "/" + id, null)))
                .containsEntry("name", "Latte")
                .containsEntry("optionGroups", List.of());
        long ofB = product(shopB, category(shopB, "B"), "B");
        expectError(call(HttpMethod.GET, ownerA, BASE + "/" + ofB, null), 404, "ER-000-004");
        jdbc.sql("UPDATE products SET deleted_at = now() WHERE id = :id")
                .param("id", id)
                .update();
        expectError(call(HttpMethod.GET, ownerA, BASE + "/" + id, null), 404, "ER-000-004");
    }

    @Test
    void update_withCurrentVersion_bumpsVersion() {
        long id = product(shopA, coffee, "Latte");
        Map<String, Object> body = request("Mocha");
        body.put("categoryId", tea);
        body.put("version", 0);
        body.put("trackStock", true);
        Map<String, Object> p = data(call(HttpMethod.PUT, ownerA, BASE + "/" + id, body));
        assertThat(p)
                .containsEntry("name", "Mocha")
                .containsEntry("categoryId", (int) tea)
                .containsEntry("trackStock", true)
                .containsEntry("version", 1);
        assertThat(menuVersion(shopA)).isEqualTo("1");
    }

    @Test
    void update_withStaleVersion_concurrentUpdate() {
        long id = product(shopA, coffee, "Latte");
        jdbc.sql("UPDATE products SET version = 3 WHERE id = :id")
                .param("id", id)
                .update();
        Map<String, Object> body = request("Mocha");
        body.put("version", 2);
        expectError(call(HttpMethod.PUT, ownerA, BASE + "/" + id, body), 409, "ER-000-005");
        assertThat(jdbc.sql("SELECT name FROM products WHERE id = :id")
                        .param("id", id)
                        .query(String.class)
                        .single())
                .isEqualTo("Latte");
    }

    @Test
    void concurrentUpdate_sameVersion_oneWins() throws Exception {
        long id = product(shopA, coffee, "Latte");
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        List<java.util.concurrent.CompletableFuture<Integer>> calls = new java.util.ArrayList<>();
        for (String name : List.of("One", "Two")) {
            Map<String, Object> body = request(name);
            body.put("version", 0);
            calls.add(java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return call(HttpMethod.PUT, ownerA, BASE + "/" + id, body)
                        .expectBody(String.class)
                        .returnResult()
                        .getStatus()
                        .value();
            }));
        }
        start.countDown();
        List<Integer> statuses = new java.util.ArrayList<>();
        for (var c : calls) {
            statuses.add(c.get());
        }
        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        assertThat(count("products WHERE version = 1")).isEqualTo(1);
    }

    @Test
    void update_withoutVersion_validation() {
        long id = product(shopA, coffee, "Latte");
        expectError(call(HttpMethod.PUT, ownerA, BASE + "/" + id, request("Mocha")), 400, "ER-000-001");
    }

    @Test
    void update_ofOtherShop_orIntoCategoryOfOtherShop_notFound() {
        long ofB = product(shopB, category(shopB, "B"), "B");
        Map<String, Object> body = request("Hacked");
        body.put("version", 0);
        expectError(call(HttpMethod.PUT, ownerA, BASE + "/" + ofB, body), 404, "ER-000-004");
        long id = product(shopA, coffee, "Latte");
        body.put("categoryId", category(shopB, "B2"));
        expectError(call(HttpMethod.PUT, ownerA, BASE + "/" + id, body), 404, "ER-000-004");
    }

    @Test
    void BR_P2_availability_employeeCanToggle_versionGoesUp() {
        long id = product(shopA, coffee, "Latte");
        Map<String, Object> r =
                data(call(HttpMethod.PATCH, employeeA, BASE + "/" + id + "/availability", Map.of("available", false)));
        assertThat(r)
                .containsEntry("id", (int) id)
                .containsEntry("available", false)
                .containsEntry("version", 1);
        assertThat(menuVersion(shopA)).isEqualTo("1");
        long ofB = product(shopB, category(shopB, "B"), "B");
        expectError(
                call(HttpMethod.PATCH, ownerA, BASE + "/" + ofB + "/availability", Map.of("available", false)),
                404,
                "ER-000-004");
        expectError(call(HttpMethod.PATCH, ownerA, BASE + "/" + id + "/availability", Map.of()), 400, "ER-000-001");
    }

    @Test
    void BR_P5_delete_isSoft() {
        long id = product(shopA, coffee, "Latte");
        ok(call(HttpMethod.DELETE, ownerA, BASE + "/" + id, null));
        assertThat(count("products WHERE id = " + id + " AND deleted_at IS NOT NULL"))
                .isEqualTo(1);
        expectError(call(HttpMethod.DELETE, ownerA, BASE + "/" + id, null), 404, "ER-000-004");
        assertThat(page(ownerA, "")).extracting(m -> m.get("id")).doesNotContain((int) id);
    }

    @Test
    void delete_ofOtherShop_notFound() {
        long ofB = product(shopB, category(shopB, "B"), "B");
        expectError(call(HttpMethod.DELETE, ownerA, BASE + "/" + ofB, null), 404, "ER-000-004");
        assertThat(count("products WHERE deleted_at IS NULL")).isEqualTo(1);
    }

    @Test
    void employee_cannotCreateUpdateDeleteOrBulk() {
        long id = product(shopA, coffee, "Latte");
        Map<String, Object> body = request("X");
        call(HttpMethod.POST, employeeA, BASE, body).expectStatus().isForbidden();
        body.put("version", 0);
        call(HttpMethod.PUT, employeeA, BASE + "/" + id, body).expectStatus().isForbidden();
        call(HttpMethod.DELETE, employeeA, BASE + "/" + id, null).expectStatus().isForbidden();
        call(HttpMethod.POST, employeeA, BASE + "/bulk", Map.of("ids", List.of(id), "action", "DELETE"))
                .expectStatus()
                .isForbidden();
        assertThat(count("products WHERE deleted_at IS NULL AND name = 'Latte'"))
                .isEqualTo(1);
    }

    @Test
    void list_filtersSortsAndPages() {
        long latte = product(shopA, coffee, "Latte");
        long mocha = product(shopA, coffee, "Mocha");
        long green = product(shopA, tea, "Green tea");
        jdbc.sql("UPDATE products SET price_satang = 9000, sku = 'MOC-1' WHERE id = :id")
                .param("id", mocha)
                .update();
        jdbc.sql("UPDATE products SET is_available = FALSE WHERE id = :id")
                .param("id", green)
                .update();
        product(shopB, category(shopB, "B"), "Latte of B");

        Map<String, Object> all = data(call(HttpMethod.GET, employeeA, BASE + "?sort=priceSatang,desc&size=2", null));
        assertThat(all).containsEntry("totalItems", 3).containsEntry("size", 2).containsEntry("page", 0);
        assertThat((List<?>) all.get("items")).hasSize(2);
        assertThat(((Map<?, ?>) ((List<?>) all.get("items")).getFirst()).get("id"))
                .isEqualTo((int) mocha);
        assertThat(((Map<?, ?>) ((List<?>) all.get("items")).getFirst()).containsKey("optionGroups"))
                .isFalse();

        assertThat(page(ownerA, "categoryId=" + tea))
                .extracting(m -> m.get("id"))
                .containsExactly((int) green);
        assertThat(page(ownerA, "available=false")).extracting(m -> m.get("id")).containsExactly((int) green);
        assertThat(page(ownerA, "q=moc-")).extracting(m -> m.get("id")).containsExactly((int) mocha);
        assertThat(page(ownerA, "q=LAT&sort=name,asc"))
                .extracting(m -> m.get("id"))
                .containsExactly((int) latte);
        assertThat(page(ownerA, "sort=name,asc"))
                .extracting(m -> m.get("name"))
                .containsExactly("Green tea", "Latte", "Mocha");
    }

    @Test
    void list_lowStockFilter() {
        long low = trackedProduct(shopA, coffee, "Low", 2);
        trackedProduct(shopA, coffee, "Plenty", 50);
        product(shopA, coffee, "Untracked");
        assertThat(page(ownerA, "lowStock=true")).extracting(m -> m.get("id")).containsExactly((int) low);
    }

    @Test
    void list_qWithWildcards_isLiteral() {
        product(shopA, coffee, "Latte");
        long percent = product(shopA, coffee, "100% cocoa");
        long under = product(shopA, coffee, "a_b");
        assertThat(search("%")).extracting(m -> m.get("id")).containsExactly((int) percent);
        assertThat(search("_")).extracting(m -> m.get("id")).containsExactly((int) under);
        assertThat(search("\\")).isEmpty();
        assertThat(search("%c%")).isEmpty();
    }

    @Test
    void list_badParameters() {
        expectError(call(HttpMethod.GET, ownerA, BASE + "?sort=deleted_at,asc", null), 400, "ER-000-001");
        expectError(call(HttpMethod.GET, ownerA, BASE + "?sort=name;drop", null), 400, "ER-000-001");
        expectError(call(HttpMethod.GET, ownerA, BASE + "?sort=name,sideways", null), 400, "ER-000-001");
        expectError(call(HttpMethod.GET, ownerA, BASE + "?size=101", null), 400, "ER-000-001");
        expectError(call(HttpMethod.GET, ownerA, BASE + "?size=0", null), 400, "ER-000-001");
        expectError(call(HttpMethod.GET, ownerA, BASE + "?page=-1", null), 400, "ER-000-001");
        expectError(call(HttpMethod.GET, ownerA, BASE + "?q=" + "x".repeat(101), null), 400, "ER-000-001");
        expectError(call(HttpMethod.GET, ownerA, BASE + "?categoryId=abc", null), 400, "ER-000-002");
    }

    @Test
    void bulk_withIdOfOtherShop_failsWhole_andNothingChanges() {
        long a1 = product(shopA, coffee, "A1");
        long ofB = product(shopB, category(shopB, "B"), "B");
        for (String action : List.of("ACTIVATE", "DEACTIVATE", "DELETE")) {
            expectError(
                    call(HttpMethod.POST, ownerA, BASE + "/bulk", Map.of("ids", List.of(a1, ofB), "action", action)),
                    404,
                    "ER-000-004");
        }
        expectError(
                call(
                        HttpMethod.POST,
                        ownerA,
                        BASE + "/bulk",
                        Map.of("ids", List.of(a1), "action", "MOVE", "categoryId", category(shopB, "B2"))),
                404,
                "ER-000-004");
        assertThat(count("products WHERE deleted_at IS NULL AND is_available AND version = 0"))
                .isEqualTo(2);
        assertThat(count("products WHERE category_id = " + coffee)).isEqualTo(1);
        assertThat(menuVersion(shopA)).isEqualTo("0");
    }

    @Test
    void bulk_actions() {
        long a1 = product(shopA, coffee, "A1");
        long a2 = product(shopA, coffee, "A2");
        assertThat(data(call(
                        HttpMethod.POST,
                        ownerA,
                        BASE + "/bulk",
                        Map.of("ids", List.of(a1, a2), "action", "DEACTIVATE"))))
                .containsEntry("affected", 2);
        assertThat(count("products WHERE NOT is_available AND version = 1")).isEqualTo(2);
        data(call(HttpMethod.POST, ownerA, BASE + "/bulk", Map.of("ids", List.of(a1), "action", "ACTIVATE")));
        assertThat(count("products WHERE is_available")).isEqualTo(1);
        data(call(
                HttpMethod.POST,
                ownerA,
                BASE + "/bulk",
                Map.of("ids", List.of(a1, a2), "action", "MOVE", "categoryId", tea)));
        assertThat(count("products WHERE category_id = " + tea)).isEqualTo(2);
        data(call(HttpMethod.POST, ownerA, BASE + "/bulk", Map.of("ids", List.of(a2), "action", "DELETE")));
        assertThat(count("products WHERE deleted_at IS NOT NULL")).isEqualTo(1);
        expectError(
                call(HttpMethod.POST, ownerA, BASE + "/bulk", Map.of("ids", List.of(a2), "action", "ACTIVATE")),
                404,
                "ER-000-004");
        assertThat(menuVersion(shopA)).isEqualTo("4");
    }

    @Test
    void bulk_badRequests() {
        long a1 = product(shopA, coffee, "A1");
        expectError(
                call(HttpMethod.POST, ownerA, BASE + "/bulk", Map.of("ids", List.of(a1), "action", "MOVE")),
                400,
                "ER-000-001");
        expectError(
                call(HttpMethod.POST, ownerA, BASE + "/bulk", Map.of("ids", List.of(a1, a1), "action", "DELETE")),
                400,
                "ER-000-001");
        expectError(
                call(HttpMethod.POST, ownerA, BASE + "/bulk", Map.of("ids", List.of(), "action", "DELETE")),
                400,
                "ER-000-001");
        expectError(
                call(HttpMethod.POST, ownerA, BASE + "/bulk", Map.of("ids", List.of(a1), "action", "EXPLODE")),
                400,
                "ER-000-001");
        List<Long> many = new java.util.ArrayList<>();
        for (long i = 1; i <= 101; i++) {
            many.add(i);
        }
        expectError(
                call(HttpMethod.POST, ownerA, BASE + "/bulk", Map.of("ids", many, "action", "DELETE")),
                400,
                "ER-000-001");
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> search(String q) {
        var response = http.get()
                .uri("/api/v1" + BASE + "?q={q}", q)
                .header(org.springframework.http.HttpHeaders.AUTHORIZATION, "Bearer " + ownerA)
                .exchange();
        return (List<Map<String, Object>>) data(response).get("items");
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> page(String token, String query) {
        return (List<Map<String, Object>>)
                data(call(HttpMethod.GET, token, BASE + "?" + query, null)).get("items");
    }
}
