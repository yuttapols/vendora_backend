package com.vendora.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.vendora.common.error.ConstraintErrorMapper;
import com.vendora.common.error.ErrorCode;
import com.vendora.support.CatalogTestSupport;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpMethod;

// fix-plan-B §1, §3, §6 (security-B H1): live categories 50, products 300, option groups 1,000 and options
// 3,000 per shop. The service answers 409 ER-003-009; V12 triggers are the last line.
class CatalogLimitsTest extends CatalogTestSupport {

    static final String PRODUCTS = "/admin/catalog/products";

    @Autowired
    ConstraintErrorMapper constraints;

    long cat;

    @BeforeEach
    void category() {
        cat = category(shopA, "Main");
    }

    // ---------------------------------------------------------------- seeding (SQL, not the API)

    private void seedCategories(long shop, int n) {
        seedCategories(shop, n, "seed-cat-");
    }

    private void seedCategories(long shop, int n, String prefix) {
        jdbc.sql("""
                        INSERT INTO categories (company_id, name, sort_order)
                        SELECT :cid, :prefix || g, 1000 + g FROM generate_series(1, :n) g""").param("cid", shop).param("prefix", prefix).param("n", n).update();
    }

    private void seedProducts(long shop, int n, String prefix) {
        jdbc.sql("""
                        INSERT INTO products (company_id, category_id, name, price_satang)
                        SELECT :cid, :cat, :prefix || g, 100 FROM generate_series(0, :n - 1) g""")
                .param("cid", shop)
                .param("cat", cat)
                .param("prefix", prefix)
                .param("n", n)
                .update();
    }

    // groups spread over products tree-0.. (20 each); options over those groups in id order (30 each).
    private void seedTree(int groups, int options) {
        seedProducts(shopA, (groups + 19) / 20, "tree-");
        jdbc.sql("""
                        INSERT INTO option_groups (company_id, product_id, name, min_select, max_select, sort_order)
                        SELECT :cid, p.id, 'G' || g, 0, 1, (g - 1) % 20
                          FROM generate_series(1, :n) g
                          JOIN products p ON p.company_id = :cid AND p.name = 'tree-' || ((g - 1) / 20)""").param("cid", shopA).param("n", groups).update();
        jdbc.sql("""
                        INSERT INTO options (company_id, option_group_id, name, price_delta_satang, sort_order)
                        SELECT :cid, gs.id, 'O' || o, 0, (o - 1) % 30
                          FROM generate_series(1, :n) o
                          JOIN (SELECT id, row_number() OVER (ORDER BY id) AS rn FROM option_groups
                                 WHERE company_id = :cid AND deleted_at IS NULL) gs
                            ON gs.rn = (o - 1) / 30 + 1""").param("cid", shopA).param("n", options).update();
    }

    private long tree(int n) {
        return jdbc.sql("SELECT id FROM products WHERE company_id = :cid AND name = :name")
                .param("cid", shopA)
                .param("name", "tree-" + n)
                .query(Long.class)
                .single();
    }

    private static Map<String, Object> productBody(long categoryId, List<Map<String, Object>> groups) {
        Map<String, Object> body = new HashMap<>(Map.of("categoryId", categoryId, "name", "New", "priceSatang", 100));
        if (groups != null) {
            body.put("optionGroups", groups);
        }
        return body;
    }

    private static Map<String, Object> group(String name, int options) {
        return Map.of(
                "name",
                name,
                "minSelect",
                0,
                "maxSelect",
                1,
                "options",
                IntStream.range(0, options)
                        .mapToObj(i -> Map.<String, Object>of("name", "o" + i, "priceDeltaSatang", 0))
                        .toList());
    }

    private void expectLimit(
            org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec response,
            String resource,
            int limit) {
        response.expectStatus()
                .isEqualTo(409)
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-003-009")
                .jsonPath("$.data.resource")
                .isEqualTo(resource)
                .jsonPath("$.data.limit")
                .isEqualTo(limit);
    }

    // ---------------------------------------------------------------- T1

    @Test
    void t1_category51_isRejected() {
        seedCategories(shopA, 49);
        jdbc.sql("UPDATE categories SET is_active = FALSE WHERE company_id = :cid AND name = 'seed-cat-1'")
                .param("cid", shopA)
                .update();
        jdbc.sql("INSERT INTO categories (company_id, name, sort_order, deleted_at) VALUES (:cid, 'gone', 9, now())")
                .param("cid", shopA)
                .update();

        expectLimit(
                call(HttpMethod.POST, ownerA, "/admin/catalog/categories", Map.of("name", "Fifty-one")),
                "CATEGORY",
                50);

        assertThat(count("categories WHERE company_id = " + shopA + " AND deleted_at IS NULL"))
                .isEqualTo(50);
        // Shop B is not affected by shop A's count.
        ok(call(HttpMethod.POST, ownerB, "/admin/catalog/categories", Map.of("name", "B")));
    }

    @Test
    void t1_product301_isRejected_countingUnavailableButNotDeleted() {
        seedProducts(shopA, 300, "p-");
        jdbc.sql("UPDATE products SET is_available = FALSE WHERE company_id = :cid AND name = 'p-0'")
                .param("cid", shopA)
                .update();
        jdbc.sql("UPDATE products SET deleted_at = now() WHERE company_id = :cid AND name = 'p-1'")
                .param("cid", shopA)
                .update();
        ok(call(HttpMethod.POST, ownerA, PRODUCTS, productBody(cat, null)));

        expectLimit(call(HttpMethod.POST, ownerA, PRODUCTS, productBody(cat, null)), "PRODUCT", 300);

        assertThat(count("products WHERE company_id = " + shopA + " AND deleted_at IS NULL"))
                .isEqualTo(300);
    }

    // ---------------------------------------------------------------- T2

    @Test
    void t2_productWithOptionsOverShopLimit_isRejected_andNotCreated() {
        seedTree(100, 2990);
        long before = count("products");

        expectLimit(
                call(HttpMethod.POST, ownerA, PRODUCTS, productBody(cat, List.of(group("Size", 11)))), "OPTION", 3000);

        assertThat(count("products")).isEqualTo(before);
        assertThat(count("options WHERE deleted_at IS NULL")).isEqualTo(2990);
        ok(call(HttpMethod.POST, ownerA, PRODUCTS, productBody(cat, List.of(group("Size", 10)))));
    }

    @Test
    void t2_productWithGroupsOverShopLimit_isRejected() {
        seedTree(1000, 0);
        long before = count("products");
        expectLimit(
                call(HttpMethod.POST, ownerA, PRODUCTS, productBody(cat, List.of(group("Size", 1)))),
                "OPTION_GROUP",
                1000);
        assertThat(count("products")).isEqualTo(before);
    }

    // ---------------------------------------------------------------- T3

    @Test
    void t3_replaceAtTheLimit_growIsRejected_sameOrSmallerIsAllowed() {
        // Group 101 (on tree-5) has no options yet, so it can grow without hitting the per-group limit of 30.
        seedTree(101, 3000);
        long small = tree(5);
        Map<String, Object> smallProduct = data(call(HttpMethod.GET, ownerA, PRODUCTS + "/" + small, null));
        int smallVersion = (Integer) smallProduct.get("version");
        @SuppressWarnings("unchecked")
        Map<String, Object> emptyGroup = ((List<Map<String, Object>>) smallProduct.get("optionGroups")).getFirst();
        List<Map<String, Object>> grown = List.of(Map.of(
                "id",
                emptyGroup.get("id"),
                "name",
                "G",
                "minSelect",
                0,
                "maxSelect",
                1,
                "options",
                List.of(Map.of("name", "new", "priceDeltaSatang", 0))));
        expectLimit(
                call(
                        HttpMethod.PUT,
                        ownerA,
                        PRODUCTS + "/" + small + "/option-groups",
                        Map.of("version", smallVersion, "groups", grown)),
                "OPTION",
                3000);
        assertThat(data(call(HttpMethod.GET, ownerA, PRODUCTS + "/" + small, null))
                        .get("version"))
                .isEqualTo(smallVersion);
        assertThat(count("options WHERE deleted_at IS NULL")).isEqualTo(3000);

        long target = tree(0);
        Map<String, Object> product = data(call(HttpMethod.GET, ownerA, PRODUCTS + "/" + target, null));
        int version = (Integer) product.get("version");
        List<Map<String, Object>> groups = asRequest(product);

        // Same count, renamed and reordered: allowed although the shop sits at 3,000.
        List<Map<String, Object>> renamed = new ArrayList<>(groups);
        java.util.Collections.reverse(renamed);
        Map<String, Object> first = new HashMap<>(renamed.getFirst());
        first.put("name", "Renamed");
        renamed.set(0, first);
        Map<String, Object> after = data(call(
                HttpMethod.PUT,
                ownerA,
                PRODUCTS + "/" + target + "/option-groups",
                Map.of("version", version, "groups", renamed)));
        assertThat(count("options WHERE deleted_at IS NULL")).isEqualTo(3000);

        // Fewer options: allowed.
        ok(call(
                HttpMethod.PUT,
                ownerA,
                PRODUCTS + "/" + target + "/option-groups",
                Map.of("version", after.get("version"), "groups", renamed.subList(0, 10))));
        assertThat(count("options WHERE deleted_at IS NULL")).isEqualTo(2700);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> asRequest(Map<String, Object> product) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> g : (List<Map<String, Object>>) product.get("optionGroups")) {
            List<Map<String, Object>> options = new ArrayList<>();
            for (Map<String, Object> o : (List<Map<String, Object>>) g.get("options")) {
                options.add(Map.of(
                        "id", o.get("id"), "name", o.get("name"), "priceDeltaSatang", o.get("priceDeltaSatang")));
            }
            out.add(Map.of(
                    "id", g.get("id"),
                    "name", g.get("name"),
                    "minSelect", g.get("minSelect"),
                    "maxSelect", g.get("maxSelect"),
                    "options", options));
        }
        return out;
    }

    // ---------------------------------------------------------------- T4

    @Test
    void t4_deletingProducts_softDeletesTheirGroupsAndOptions_andFreesTheLimit() {
        seedTree(100, 3000);
        long single = tree(0);
        long bulk = tree(1);

        ok(call(HttpMethod.DELETE, ownerA, PRODUCTS + "/" + single, null));
        assertThat(count("option_groups WHERE product_id = " + single + " AND deleted_at IS NULL"))
                .isZero();
        assertThat(count("options o JOIN option_groups g ON g.id = o.option_group_id WHERE g.product_id = " + single
                        + " AND o.deleted_at IS NULL"))
                .isZero();
        assertThat(count("options WHERE deleted_at IS NULL")).isEqualTo(2400);

        ok(call(HttpMethod.POST, ownerA, PRODUCTS + "/bulk", Map.of("ids", List.of(bulk), "action", "DELETE")));
        assertThat(count("option_groups WHERE product_id = " + bulk + " AND deleted_at IS NULL"))
                .isZero();
        assertThat(count("options WHERE deleted_at IS NULL")).isEqualTo(1800);
        // Rows stay for past orders (C4).
        assertThat(count("options")).isEqualTo(3000);

        ok(call(HttpMethod.POST, ownerA, PRODUCTS, productBody(cat, List.of(group("Size", 30)))));
    }

    // ---------------------------------------------------------------- T5

    // The DB triggers use the same numbers as CatalogLimits and map to ER-003-009.
    @Test
    void t5_databaseBackstop_matchesCatalogLimits_andMapsToCatalogLimitReached() {
        // "Main" from @BeforeEach is the first one.
        seedCategories(shopA, CatalogLimits.MAX_CATEGORIES - 1);
        assertBackstop(() -> seedCategories(shopA, 1, "extra-"), "ck_categories_max_per_shop");

        seedProducts(shopA, CatalogLimits.MAX_PRODUCTS, "p-");
        assertBackstop(() -> seedProducts(shopA, 1, "extra-"), "ck_products_max_per_shop");
    }

    @Test
    void t5_databaseBackstop_optionGroupsAndOptions() {
        seedTree(CatalogLimits.MAX_OPTION_GROUPS, CatalogLimits.MAX_OPTIONS);
        // Targets stay under the per-product (20) and per-group (30) limits of V9, so only the shop limit trips.
        seedProducts(shopA, 1, "lone-");
        long lone = jdbc.sql("SELECT id FROM products WHERE company_id = :cid AND name = 'lone-0'")
                .param("cid", shopA)
                .query(Long.class)
                .single();
        assertBackstop(
                () -> jdbc.sql("""
                                INSERT INTO option_groups (company_id, product_id, name, min_select, max_select, sort_order)
                                VALUES (:cid, :p, 'over', 0, 1, 0)""").param("cid", shopA).param("p", lone).update(), "ck_option_groups_max_per_shop");
        long emptyGroup = jdbc.sql("SELECT min(id) FROM option_groups WHERE product_id = :p")
                .param("p", tree(49))
                .query(Long.class)
                .single();
        jdbc.sql(
                        "UPDATE options SET deleted_at = now() WHERE id = (SELECT min(id) FROM options WHERE company_id = :cid)")
                .param("cid", shopA)
                .update();
        assertBackstop(
                () -> jdbc.sql("""
                                INSERT INTO options (company_id, option_group_id, name, price_delta_satang, sort_order)
                                VALUES (:cid, :g, 'a', 0, 0), (:cid, :g, 'b', 0, 1)""").param("cid", shopA).param("g", emptyGroup).update(), "ck_options_max_per_shop");
    }

    // One more than the Java constant must fail in the database, with the expected constraint name.
    private void assertBackstop(Runnable insert, String constraint) {
        Throwable error = catchThrowable(insert::run);
        assertThat(error).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(((org.postgresql.util.PSQLException)
                                org.springframework.core.NestedExceptionUtils.getMostSpecificCause(error))
                        .getServerErrorMessage()
                        .getConstraint())
                .isEqualTo(constraint);
        assertThat(constraints.map((DataIntegrityViolationException) error)).isEqualTo(ErrorCode.CATALOG_LIMIT_REACHED);
    }

    // ---------------------------------------------------------------- T6

    @Test
    void t6_concurrentCreatesAt299_exactlyOneWins_restGet409() throws Exception {
        seedProducts(shopA, 299, "p-");
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    var response = call(HttpMethod.POST, ownerA, PRODUCTS, productBody(cat, null));
                    var body = response.expectBody(Map.class).returnResult();
                    int status = body.getStatus().value();
                    if (status != 200) {
                        // With data: refused by the service under the shop lock, not by the trigger at commit.
                        assertThat(body.getResponseBody())
                                .containsEntry("errorCode", "ER-003-009")
                                .containsEntry("data", Map.of("resource", "PRODUCT", "limit", 300));
                    }
                    return status;
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : results) {
                statuses.add(f.get());
            }
            assertThat(statuses).containsOnly(200, 409);
            assertThat(statuses.stream().filter(s -> s == 200)).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("products WHERE company_id = " + shopA + " AND deleted_at IS NULL"))
                .isEqualTo(300);
    }

    // ---------------------------------------------------------------- T14

    @Test
    void t14_reorderAcceptsAtMost50Ids() {
        List<Long> ids = java.util.stream.LongStream.rangeClosed(1, 51).boxed().toList();
        call(HttpMethod.PUT, ownerA, "/admin/catalog/categories/order", Map.of("ids", ids))
                .expectStatus()
                .isBadRequest()
                .expectBody()
                .jsonPath("$.errorCode")
                .isEqualTo("ER-000-001")
                .jsonPath("$.data.fieldErrors[0].field")
                .isEqualTo("ids");
        assertThat(com.vendora.catalog.dto.CategoryOrderRequest.MAX_IDS).isEqualTo(CatalogLimits.MAX_CATEGORIES);
    }
}
