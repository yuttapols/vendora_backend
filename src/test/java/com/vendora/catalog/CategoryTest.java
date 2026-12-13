package com.vendora.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.CatalogTestSupport;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class CategoryTest extends CatalogTestSupport {

    static final String BASE = "/admin/catalog/categories";

    @Test
    void list_includesInactive_excludesDeleted_countsLiveProducts_inSortOrder() {
        long coffee = category(shopA, "Coffee");
        long tea = category(shopA, "Tea");
        long gone = category(shopA, "Gone");
        jdbc.sql("UPDATE categories SET is_active = FALSE, sort_order = 0 WHERE id = :id")
                .param("id", tea)
                .update();
        jdbc.sql("UPDATE categories SET deleted_at = now() WHERE id = :id")
                .param("id", gone)
                .update();
        product(shopA, coffee, "Latte");
        long deleted = product(shopA, coffee, "Mocha");
        jdbc.sql("UPDATE products SET deleted_at = now() WHERE id = :id")
                .param("id", deleted)
                .update();
        category(shopB, "Secret of B");

        List<Map<String, Object>> rows = list(employeeA);

        assertThat(rows).extracting(r -> r.get("name")).containsExactly("Tea", "Coffee");
        assertThat(rows.get(0)).containsEntry("active", false).containsEntry("itemCount", 0);
        assertThat(rows.get(1)).containsEntry("id", (int) coffee).containsEntry("itemCount", 1);
    }

    @Test
    void create_trims_appendsToEnd_defaultsActive_invalidatesMenu() {
        category(shopA, "Coffee");
        Map<String, Object> created =
                data(call(HttpMethod.POST, ownerA, BASE, Map.of("name", "  Tea  ", "nameEn", " ")));
        assertThat(created)
                .containsEntry("name", "Tea")
                .containsEntry("sortOrder", 2)
                .containsEntry("active", true)
                .containsEntry("itemCount", 0)
                .doesNotContainKey("nameEn");
        assertThat(menuVersion(shopA)).isEqualTo("1");
        assertThat(redis.getExpire("c:" + shopA + ":menu:ver")).isPositive();
    }

    @Test
    void create_duplicateNameIgnoringCase_conflict_andMenuNotInvalidated() {
        category(shopA, "Coffee");
        expectError(call(HttpMethod.POST, ownerA, BASE, Map.of("name", "COFFEE")), 409, "ER-003-002");
        assertThat(menuVersion(shopA)).isNull();
    }

    @Test
    void create_sameNameAsOtherShop_ok() {
        category(shopB, "Coffee");
        call(HttpMethod.POST, ownerA, BASE, Map.of("name", "Coffee"))
                .expectStatus()
                .isOk();
    }

    @Test
    void create_invalid_validation() {
        expectError(call(HttpMethod.POST, ownerA, BASE, Map.of("name", " ")), 400, "ER-000-001");
        expectError(call(HttpMethod.POST, ownerA, BASE, Map.of("name", "x".repeat(61))), 400, "ER-000-001");
        expectError(call(HttpMethod.POST, ownerA, BASE, Map.of("name", "Co\u0000ffee")), 400, "ER-000-001");
        expectError(
                call(HttpMethod.POST, ownerA, BASE, Map.of("name", "Coffee", "nameEn", "x".repeat(61))),
                400,
                "ER-000-001");
    }

    @Test
    void employee_cannotChangeCategories() {
        long id = category(shopA, "Coffee");
        expectForbidden(call(HttpMethod.POST, employeeA, BASE, Map.of("name", "Tea")));
        expectForbidden(call(HttpMethod.PUT, employeeA, BASE + "/" + id, Map.of("name", "Tea", "active", true)));
        expectForbidden(call(HttpMethod.DELETE, employeeA, BASE + "/" + id, null));
        expectForbidden(call(HttpMethod.PUT, employeeA, BASE + "/order", Map.of("ids", List.of(id))));
    }

    @Test
    void update_changesNameAndActive() {
        long id = category(shopA, "Coffee");
        Map<String, Object> updated = data(call(
                HttpMethod.PUT,
                ownerA,
                BASE + "/" + id,
                Map.of("name", "Kaffee", "nameEn", "Coffee", "active", false)));
        assertThat(updated)
                .containsEntry("name", "Kaffee")
                .containsEntry("nameEn", "Coffee")
                .containsEntry("active", false);
        assertThat(menuVersion(shopA)).isEqualTo("1");
    }

    @Test
    void update_ofOtherShopOrDeleted_notFound() {
        long ofB = category(shopB, "B");
        expectError(
                call(HttpMethod.PUT, ownerA, BASE + "/" + ofB, Map.of("name", "X", "active", true)), 404, "ER-000-004");
        long gone = category(shopA, "Gone");
        jdbc.sql("UPDATE categories SET deleted_at = now() WHERE id = :id")
                .param("id", gone)
                .update();
        expectError(
                call(HttpMethod.PUT, ownerA, BASE + "/" + gone, Map.of("name", "X", "active", true)),
                404,
                "ER-000-004");
        assertThat(jdbc.sql("SELECT name FROM categories WHERE id = :id")
                        .param("id", ofB)
                        .query(String.class)
                        .single())
                .isEqualTo("B");
    }

    @Test
    void update_toDuplicateName_conflict() {
        category(shopA, "Coffee");
        long tea = category(shopA, "Tea");
        expectError(
                call(HttpMethod.PUT, ownerA, BASE + "/" + tea, Map.of("name", "coffee", "active", true)),
                409,
                "ER-003-002");
    }

    @Test
    void update_activeMissing_validation() {
        long id = category(shopA, "Coffee");
        expectError(call(HttpMethod.PUT, ownerA, BASE + "/" + id, Map.of("name", "X")), 400, "ER-000-001");
    }

    @Test
    void delete_withLiveProducts_categoryNotEmpty() {
        long id = category(shopA, "Coffee");
        product(shopA, id, "Latte");
        expectError(call(HttpMethod.DELETE, ownerA, BASE + "/" + id, null), 409, "ER-003-001");
        assertThat(count("categories WHERE deleted_at IS NULL")).isEqualTo(1);
    }

    @Test
    void delete_empty_softDeletes_andNameCanBeReused() {
        long id = category(shopA, "Coffee");
        long old = product(shopA, id, "Old");
        jdbc.sql("UPDATE products SET deleted_at = now() WHERE id = :id")
                .param("id", old)
                .update();

        ok(call(HttpMethod.DELETE, ownerA, BASE + "/" + id, null));

        assertThat(count("categories WHERE id = " + id + " AND deleted_at IS NOT NULL"))
                .isEqualTo(1);
        assertThat(list(ownerA)).isEmpty();
        call(HttpMethod.POST, ownerA, BASE, Map.of("name", "Coffee"))
                .expectStatus()
                .isOk();
        expectError(call(HttpMethod.DELETE, ownerA, BASE + "/" + id, null), 404, "ER-000-004");
    }

    @Test
    void delete_ofOtherShop_notFound() {
        long ofB = category(shopB, "B");
        expectError(call(HttpMethod.DELETE, ownerA, BASE + "/" + ofB, null), 404, "ER-000-004");
        assertThat(count("categories WHERE id = " + ofB + " AND deleted_at IS NULL"))
                .isEqualTo(1);
    }

    @Test
    void order_reordersAllCategories() {
        long a = category(shopA, "A");
        long b = category(shopA, "B");
        long c = category(shopA, "C");
        List<?> rows = (List<?>) ok(call(HttpMethod.PUT, ownerA, BASE + "/order", Map.of("ids", List.of(c, a, b))))
                .get("data");
        assertThat(rows.stream().map(r -> (Object) ((Map<?, ?>) r).get("name")).toList())
                .containsExactly("C", "A", "B");
        assertThat(list(ownerA)).extracting(r -> r.get("name")).containsExactly("C", "A", "B");
    }

    @Test
    void order_incompleteOrDuplicate_validation() {
        long a = category(shopA, "A");
        long b = category(shopA, "B");
        expectError(call(HttpMethod.PUT, ownerA, BASE + "/order", Map.of("ids", List.of(a))), 400, "ER-000-001");
        expectError(call(HttpMethod.PUT, ownerA, BASE + "/order", Map.of("ids", List.of(a, b, a))), 400, "ER-000-001");
        Map<String, Object> nullIds = new HashMap<>();
        nullIds.put("ids", null);
        expectError(call(HttpMethod.PUT, ownerA, BASE + "/order", nullIds), 400, "ER-000-001");
    }

    // security-A L2: the list is capped before the service locks every category of the shop.
    @Test
    void order_moreThan200Ids_isValidationError() {
        List<Long> ids = java.util.stream.LongStream.rangeClosed(1, 201).boxed().toList();
        call(HttpMethod.PUT, ownerA, BASE + "/order", Map.of("ids", ids))
                .expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-000-001")
                .jsonPath("$.data.fieldErrors[0].field")
                .isEqualTo("ids");
    }

    @Test
    void order_withIdOfOtherShop_notFound_andNothingChanges() {
        long a = category(shopA, "A");
        long ofB = category(shopB, "B");
        expectError(call(HttpMethod.PUT, ownerA, BASE + "/order", Map.of("ids", List.of(ofB, a))), 404, "ER-000-004");
        assertThat(jdbc.sql("SELECT sort_order FROM categories WHERE id = :id")
                        .param("id", ofB)
                        .query(Integer.class)
                        .single())
                .isEqualTo(1);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> list(String token) {
        return (List<Map<String, Object>>)
                ok(call(HttpMethod.GET, token, BASE, null)).get("data");
    }

    private static void expectForbidden(org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec r) {
        r.expectStatus().isForbidden();
    }
}
