package com.vendora.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.CatalogTestSupport;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class OptionGroupTest extends CatalogTestSupport {

    long coffee;
    long latte;

    @BeforeEach
    void product() {
        coffee = category(shopA, "Coffee");
        latte = product(shopA, coffee, "Latte");
    }

    static Map<String, Object> option(Long id, String name, long delta) {
        Map<String, Object> o = new HashMap<>();
        o.put("id", id);
        o.put("name", name);
        o.put("priceDeltaSatang", delta);
        return o;
    }

    static Map<String, Object> group(Long id, String name, int min, int max, List<Map<String, Object>> options) {
        Map<String, Object> g = new HashMap<>();
        g.put("id", id);
        g.put("name", name);
        g.put("minSelect", min);
        g.put("maxSelect", max);
        g.put("options", options);
        return g;
    }

    static List<Map<String, Object>> sweetnessAndSize() {
        return List.of(
                group(null, "Sweetness", 1, 1, List.of(option(null, "Less", 0), option(null, "Normal", 0))),
                group(null, "Extra", 0, 2, List.of(option(null, "+shot", 1500), option(null, "Oat milk", 1000))));
    }

    private org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec put(
            String token, long product, Integer version, List<Map<String, Object>> groups) {
        Map<String, Object> body = new HashMap<>();
        body.put("version", version);
        body.put("groups", groups);
        return call(HttpMethod.PUT, token, "/admin/catalog/products/" + product + "/option-groups", body);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> groups(Map<String, Object> product) {
        return (List<Map<String, Object>>) product.get("optionGroups");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> options(Map<String, Object> group) {
        return (List<Map<String, Object>>) group.get("options");
    }

    private static long id(Map<String, Object> row) {
        return ((Number) row.get("id")).longValue();
    }

    @Test
    void replace_createsGroupsInOrder_bumpsVersion_invalidatesMenu() {
        Map<String, Object> p = data(put(ownerA, latte, 0, sweetnessAndSize()));
        assertThat(p).containsEntry("version", 1);
        assertThat(groups(p)).extracting(g -> g.get("name")).containsExactly("Sweetness", "Extra");
        assertThat(options(groups(p).get(1)))
                .extracting(o -> o.get("name"), o -> o.get("priceDeltaSatang"), o -> o.get("available"))
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("+shot", 1500, true),
                        org.assertj.core.groups.Tuple.tuple("Oat milk", 1000, true));
        assertThat(menuVersion(shopA)).isEqualTo("1");
        Map<String, Object> detail = data(call(HttpMethod.GET, employeeA, "/admin/catalog/products/" + latte, null));
        assertThat(groups(detail)).hasSize(2);
    }

    @Test
    void replace_updatesById_andSoftDeletesWhatIsLeftOut() {
        Map<String, Object> p = data(put(ownerA, latte, 0, sweetnessAndSize()));
        Map<String, Object> sweet = groups(p).get(0);
        long less = id(options(sweet).get(0));
        long normal = id(options(sweet).get(1));
        long extra = id(groups(p).get(1));

        Map<String, Object> again = data(put(
                ownerA,
                latte,
                1,
                List.of(group(
                        id(sweet), "Sugar", 0, 1, List.of(option(less, "Less sugar", 0), option(null, "None", 0))))));

        assertThat(again).containsEntry("version", 2);
        assertThat(groups(again)).singleElement().satisfies(g -> {
            assertThat(g).containsEntry("id", (int) id(sweet)).containsEntry("name", "Sugar");
            assertThat(options(g)).extracting(o -> o.get("name")).containsExactly("Less sugar", "None");
            assertThat(options(g).get(0)).containsEntry("id", (int) less);
        });
        assertThat(count("options WHERE id = " + normal + " AND deleted_at IS NOT NULL"))
                .isEqualTo(1);
        assertThat(count("option_groups WHERE id = " + extra + " AND deleted_at IS NOT NULL"))
                .isEqualTo(1);
        assertThat(count("options WHERE option_group_id = " + extra + " AND deleted_at IS NULL"))
                .isZero();
        assertThat(count("options")).isEqualTo(5);
    }

    @Test
    void replace_withEmptyList_removesAll() {
        data(put(ownerA, latte, 0, sweetnessAndSize()));
        assertThat(groups(data(put(ownerA, latte, 1, List.of())))).isEmpty();
        assertThat(count("option_groups WHERE deleted_at IS NULL")).isZero();
    }

    @Test
    void BR_P3_minMaxRules() {
        expectField(
                put(
                        ownerA,
                        latte,
                        0,
                        List.of(group(null, "G", 2, 1, List.of(option(null, "a", 0), option(null, "b", 0))))),
                "groups[0].minSelect");
        expectField(
                put(ownerA, latte, 0, List.of(group(null, "G", 0, 0, List.of(option(null, "a", 0))))),
                "groups[0].maxSelect");
        expectField(
                put(
                        ownerA,
                        latte,
                        0,
                        List.of(sweetnessAndSize().get(0), group(null, "G", 0, 2, List.of(option(null, "a", 0))))),
                "groups[1].maxSelect");
        expectError(put(ownerA, latte, 0, List.of(group(null, "G", 0, 1, List.of()))), 400, "ER-000-001");
        expectError(
                put(ownerA, latte, 0, List.of(group(null, "G", -1, 1, List.of(option(null, "a", 0))))),
                400,
                "ER-000-001");
        assertThat(count("option_groups")).isZero();
    }

    @Test
    void BR_P4_negativePriceDelta_validation() {
        expectError(
                put(ownerA, latte, 0, List.of(group(null, "G", 0, 1, List.of(option(null, "a", -1))))),
                400,
                "ER-000-001");
        expectError(
                put(ownerA, latte, 0, List.of(group(null, "G", 0, 1, List.of(option(null, "a", 10_000_001))))),
                400,
                "ER-000-001");
    }

    @Test
    void Q11_limits() {
        List<Map<String, Object>> many = new ArrayList<>();
        for (int i = 0; i < 21; i++) {
            many.add(group(null, "G" + i, 0, 1, List.of(option(null, "a", 0))));
        }
        expectError(put(ownerA, latte, 0, many), 400, "ER-000-001");
        List<Map<String, Object>> options = new ArrayList<>();
        for (int i = 0; i < 31; i++) {
            options.add(option(null, "o" + i, 0));
        }
        expectError(put(ownerA, latte, 0, List.of(group(null, "G", 0, 1, options))), 400, "ER-000-001");
        expectError(
                put(ownerA, latte, 0, List.of(group(null, "x".repeat(61), 0, 1, List.of(option(null, "a", 0))))),
                400,
                "ER-000-001");
    }

    @Test
    void idsOfAnotherProductInSameShop_notFound() {
        long mocha = product(shopA, coffee, "Mocha");
        Map<String, Object> other = data(put(ownerA, mocha, 0, sweetnessAndSize()));
        long otherGroup = id(groups(other).get(0));
        long otherOption = id(options(groups(other).get(0)).get(0));

        expectError(
                put(ownerA, latte, 0, List.of(group(otherGroup, "Stolen", 0, 1, List.of(option(null, "a", 0))))),
                404,
                "ER-000-004");
        expectError(
                put(ownerA, latte, 0, List.of(group(null, "G", 0, 1, List.of(option(otherOption, "Stolen", 0))))),
                404,
                "ER-000-004");
        assertThat(count("option_groups WHERE product_id = " + latte)).isZero();
        assertThat(count("option_groups WHERE product_id = " + mocha + " AND deleted_at IS NULL"))
                .isEqualTo(2);
    }

    @Test
    void optionMovedToAnotherGroupOfSameProduct_notFound() {
        Map<String, Object> p = data(put(ownerA, latte, 0, sweetnessAndSize()));
        long extra = id(groups(p).get(1));
        long less = id(options(groups(p).get(0)).get(0));
        expectError(
                put(ownerA, latte, 1, List.of(group(extra, "Extra", 0, 1, List.of(option(less, "Moved", 0))))),
                404,
                "ER-000-004");
    }

    @Test
    void idsOfOtherShop_notFound() {
        long productB = product(shopB, category(shopB, "B"), "B");
        Map<String, Object> ofB = data(put(ownerB, productB, 0, sweetnessAndSize()));
        long groupB = id(groups(ofB).get(0));
        long optionB = id(options(groups(ofB).get(0)).get(0));
        expectError(
                put(ownerA, latte, 0, List.of(group(groupB, "X", 0, 1, List.of(option(null, "a", 0))))),
                404,
                "ER-000-004");
        expectError(
                put(ownerA, latte, 0, List.of(group(null, "X", 0, 1, List.of(option(optionB, "a", 0))))),
                404,
                "ER-000-004");
        expectError(put(ownerA, productB, 1, sweetnessAndSize()), 404, "ER-000-004");
        assertThat(count("option_groups WHERE product_id = " + productB + " AND deleted_at IS NULL"))
                .isEqualTo(2);
        assertThat(jdbc.sql("SELECT name FROM options WHERE id = :id")
                        .param("id", optionB)
                        .query(String.class)
                        .single())
                .isEqualTo("Less");
    }

    @Test
    void duplicateIdsInRequest_validation() {
        Map<String, Object> p = data(put(ownerA, latte, 0, sweetnessAndSize()));
        long sweet = id(groups(p).get(0));
        long less = id(options(groups(p).get(0)).get(0));
        expectError(
                put(
                        ownerA,
                        latte,
                        1,
                        List.of(
                                group(sweet, "A", 0, 1, List.of(option(null, "a", 0))),
                                group(sweet, "B", 0, 1, List.of(option(null, "b", 0))))),
                400,
                "ER-000-001");
        expectError(
                put(
                        ownerA,
                        latte,
                        1,
                        List.of(group(sweet, "A", 0, 1, List.of(option(less, "a", 0), option(less, "b", 0))))),
                400,
                "ER-000-001");
    }

    @Test
    void staleOrMissingVersion() {
        data(put(ownerA, latte, 0, sweetnessAndSize()));
        expectError(put(ownerA, latte, 0, sweetnessAndSize()), 409, "ER-000-005");
        expectError(put(ownerA, latte, null, sweetnessAndSize()), 400, "ER-000-001");
        assertThat(count("option_groups WHERE deleted_at IS NULL")).isEqualTo(2);
    }

    // Two admins save the same version at once: one wins, the other gets 409 and changes nothing.
    @Test
    void concurrentReplace_oneWins() throws Exception {
        for (int round = 0; round < 5; round++) {
            int version = ((Number) data(call(HttpMethod.GET, ownerA, "/admin/catalog/products/" + latte, null))
                            .get("version"))
                    .intValue();
            java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
            List<java.util.concurrent.CompletableFuture<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                calls.add(java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return put(ownerA, latte, version, sweetnessAndSize())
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
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
            assertThat(count("option_groups WHERE deleted_at IS NULL")).isEqualTo(2);
        }
    }

    @Test
    void employee_forbidden() {
        put(employeeA, latte, 0, sweetnessAndSize()).expectStatus().isForbidden();
    }

    @Test
    void createProduct_withOptionGroups() {
        Map<String, Object> body = new HashMap<>();
        body.put("categoryId", coffee);
        body.put("name", "Americano");
        body.put("priceSatang", 5500);
        body.put("optionGroups", sweetnessAndSize());
        Map<String, Object> p = data(call(HttpMethod.POST, ownerA, "/admin/catalog/products", body));
        assertThat(p).containsEntry("version", 0);
        assertThat(groups(p)).extracting(g -> g.get("name")).containsExactly("Sweetness", "Extra");

        body.put("name", "Bad");
        body.put("optionGroups", List.of(group(null, "G", 2, 1, List.of(option(null, "a", 0)))));
        expectError(call(HttpMethod.POST, ownerA, "/admin/catalog/products", body), 400, "ER-000-001");
        assertThat(count("products WHERE name = 'Bad'")).isZero();
    }

    private static void expectField(
            org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec r, String field) {
        r.expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-000-001")
                .jsonPath("$.data.fieldErrors[0].field")
                .isEqualTo(field);
    }
}
