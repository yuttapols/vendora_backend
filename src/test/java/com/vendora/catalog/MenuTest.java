package com.vendora.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.catalog.dto.MenuDto;
import com.vendora.catalog.service.MenuCache;
import com.vendora.catalog.service.MenuService;
import com.vendora.common.config.VendoraProperties;
import com.vendora.support.CatalogTestSupport;
import com.vendora.support.DeadRedis;
import com.vendora.support.TestImages;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.json.JsonMapper;

// Task 2.5: GET /public/shops/{slug}/menu with a versioned Redis cache (design §2.6, §5).
class MenuTest extends CatalogTestSupport {

    @Autowired
    MenuCache menuCache;

    @Autowired
    MenuService menuService;

    @Autowired
    JsonMapper json;

    @Autowired
    VendoraProperties props;

    long coffee;
    long cakes;
    long latte;
    long mocha;
    long cheesecake;
    long sweetness;
    long lessSweet;

    @BeforeEach
    void menu() {
        coffee = category(shopA, "กาแฟ");
        cakes = category(shopA, "เค้ก");
        jdbc.sql("UPDATE categories SET name_en = 'Coffee' WHERE id = :id")
                .param("id", coffee)
                .update();
        latte = product(shopA, coffee, "ลาเต้");
        mocha = product(shopA, coffee, "มอคค่า");
        cheesecake = trackedProduct(shopA, cakes, "ชีสเค้ก", 3);
        jdbc.sql("""
                        UPDATE products SET name_en = 'Latte', description = 'นมสด', description_en = 'Fresh milk',
                               sku = 'SKU-LATTE', sort_order = 1, low_stock_threshold = 9
                         WHERE id = :id""").param("id", latte).update();
        jdbc.sql("UPDATE products SET sort_order = 2 WHERE id = :id")
                .param("id", mocha)
                .update();
        sweetness = jdbc.sql("""
                        INSERT INTO option_groups (company_id, product_id, name, name_en, min_select, max_select, sort_order)
                        VALUES (:cid, :pid, 'ความหวาน', 'Sweetness', 1, 1, 0) RETURNING id""")
                .param("cid", shopA)
                .param("pid", latte)
                .query(Long.class)
                .single();
        lessSweet = option(sweetness, "หวานน้อย", 0, true, 0);
        option(sweetness, "หวานมาก", 500, false, 1);
    }

    private long option(long group, String name, long delta, boolean available, int sort) {
        return jdbc.sql("""
                        INSERT INTO options (company_id, option_group_id, name, price_delta_satang, is_available, sort_order)
                        VALUES (:cid, :g, :name, :delta, :available, :sort) RETURNING id""")
                .param("cid", shopA)
                .param("g", group)
                .param("name", name)
                .param("delta", delta)
                .param("available", available)
                .param("sort", sort)
                .query(Long.class)
                .single();
    }

    // ---------------------------------------------------------------- content

    @Test
    void menu_listsCategoriesProductsAndOptions_inDisplayOrder() {
        Map<String, Object> menu = menu("shop-a", "?locale=th");

        assertThat(menu).containsEntry("locale", "th");
        List<Map<String, Object>> categories = list(menu, "categories");
        assertThat(categories).extracting(c -> c.get("name")).containsExactly("กาแฟ", "เค้ก");
        List<Map<String, Object>> drinks = list(categories.get(0), "products");
        assertThat(drinks).extracting(p -> p.get("name")).containsExactly("ลาเต้", "มอคค่า");
        Map<String, Object> first = drinks.get(0);
        assertThat(first)
                .containsEntry("id", (int) latte)
                .containsEntry("description", "นมสด")
                .containsEntry("priceSatang", 5000)
                .containsEntry("orderable", true)
                .containsEntry("soldOut", false);
        Map<String, Object> group = list(first, "optionGroups").getFirst();
        assertThat(group)
                .containsEntry("id", (int) sweetness)
                .containsEntry("name", "ความหวาน")
                .containsEntry("minSelect", 1)
                .containsEntry("maxSelect", 1);
        // BR-P4: an option that is switched off is still sent, the storefront greys it out.
        assertThat(list(group, "options"))
                .extracting(o -> o.get("name") + ":" + o.get("priceDeltaSatang") + ":" + o.get("available"))
                .containsExactly("หวานน้อย:0:true", "หวานมาก:500:false");
    }

    // Q4: customers never see stock numbers or internal fields.
    @Test
    void q4_menu_hidesStockSkuVersionAndInternalFields() {
        String body = raw("shop-a", "?locale=th")
                .expectStatus()
                .isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        assertThat(body)
                .doesNotContain("stockQty")
                .doesNotContain("lowStockThreshold")
                .doesNotContain("SKU-LATTE")
                .doesNotContain("\"sku\"")
                .doesNotContain("\"version\"")
                .doesNotContain("trackStock")
                .doesNotContain("imageId")
                .doesNotContain("companyId")
                .doesNotContain("sortOrder");
    }

    // BR-P2 + Q3: deleted products, inactive or deleted categories and empty categories are hidden.
    @Test
    void brP2_hidesDeletedProducts_inactiveAndEmptyCategories() {
        long empty = category(shopA, "ว่าง");
        long hidden = category(shopA, "ปิด");
        product(shopA, hidden, "ในหมวดที่ปิด");
        jdbc.sql("UPDATE categories SET is_active = FALSE WHERE id = :id")
                .param("id", hidden)
                .update();
        jdbc.sql("UPDATE products SET deleted_at = now() WHERE id = :id")
                .param("id", mocha)
                .update();

        List<Map<String, Object>> categories = list(menu("shop-a", "?locale=th"), "categories");

        assertThat(categories).extracting(c -> c.get("id")).containsExactly((int) coffee, (int) cakes);
        assertThat(categories).extracting(c -> c.get("id")).doesNotContain((int) empty, (int) hidden);
        assertThat(list(categories.get(0), "products"))
                .extracting(p -> p.get("id"))
                .containsExactly((int) latte);
    }

    // Q2: a product switched off is shown but cannot be ordered.
    @Test
    void q2_unavailableProduct_isShownButNotOrderable() {
        jdbc.sql("UPDATE products SET is_available = FALSE WHERE id = :id")
                .param("id", mocha)
                .update();
        Map<String, Object> product = product(menu("shop-a", "?locale=th"), mocha);
        assertThat(product).containsEntry("orderable", false).containsEntry("soldOut", false);
    }

    // BR-S8: a tracked product with 0 left is sold out; an untracked one never is.
    @Test
    void brS8_soldOut_onlyForTrackedProductsAtZero() {
        jdbc.sql("UPDATE products SET stock_qty = 0 WHERE id = :id")
                .param("id", cheesecake)
                .update();
        jdbc.sql("UPDATE products SET stock_qty = 0, track_stock = FALSE WHERE id = :id")
                .param("id", latte)
                .update();
        Map<String, Object> menu = menu("shop-a", "?locale=th");
        assertThat(product(menu, cheesecake)).containsEntry("soldOut", true).containsEntry("orderable", false);
        assertThat(product(menu, latte)).containsEntry("soldOut", false).containsEntry("orderable", true);
    }

    @Test
    void deletedOptionsAndGroups_areNotSent() {
        jdbc.sql("UPDATE options SET deleted_at = now() WHERE id = :id")
                .param("id", lessSweet)
                .update();
        Map<String, Object> group = list(product(menu("shop-a", "?locale=th"), latte), "optionGroups")
                .getFirst();
        assertThat(list(group, "options")).extracting(o -> o.get("name")).containsExactly("หวานมาก");

        jdbc.sql("UPDATE option_groups SET deleted_at = now() WHERE id = :id")
                .param("id", sweetness)
                .update();
        bumpVersion(shopA);
        assertThat(product(menu("shop-a", "?locale=th"), latte)).doesNotContainKey("optionGroups");
    }

    // BR-P1: English falls back to Thai when the English text is empty.
    @Test
    void brP1_english_fallsBackToThai() {
        Map<String, Object> menu = menu("shop-a", "?locale=en");
        assertThat(menu).containsEntry("locale", "en");
        List<Map<String, Object>> categories = list(menu, "categories");
        assertThat(categories).extracting(c -> c.get("name")).containsExactly("Coffee", "เค้ก");
        assertThat(product(menu, latte)).containsEntry("name", "Latte").containsEntry("description", "Fresh milk");
        assertThat(product(menu, mocha)).containsEntry("name", "มอคค่า");
        Map<String, Object> group = list(product(menu, latte), "optionGroups").getFirst();
        assertThat(group).containsEntry("name", "Sweetness");
        assertThat(list(group, "options")).extracting(o -> o.get("name")).containsExactly("หวานน้อย", "หวานมาก");
    }

    // design §2.6: ?locale= wins, then Accept-Language, then the shop's default language.
    @Test
    void locale_param_thenAcceptLanguage_thenShopDefault() {
        jdbc.sql("UPDATE companies SET default_locale = 'en' WHERE id = :id")
                .param("id", shopA)
                .update();
        assertThat(menu("shop-a", "")).containsEntry("locale", "en");
        assertThat(menu("shop-a", "?locale=fr")).containsEntry("locale", "en");
        assertThat(data(withLanguage("", "th-TH,th;q=0.9"))).containsEntry("locale", "th");
        assertThat(data(withLanguage("", "fr-FR, en;q=0.5"))).containsEntry("locale", "en");
        assertThat(data(withLanguage("?locale=th", "en"))).containsEntry("locale", "th");
        assertThat(data(withLanguage("", "fr-FR"))).containsEntry("locale", "en");
    }

    @Test
    void imageUrls_comeFromCloudinary() {
        MultipartBodyBuilder body = new MultipartBodyBuilder();
        body.part("file", new ByteArrayResource(TestImages.jpeg(300)) {
                    @Override
                    public String getFilename() {
                        return "a.jpg";
                    }
                })
                .contentType(MediaType.IMAGE_JPEG);
        Map<String, Object> uploaded = data(http.post()
                .uri("/api/v1/admin/catalog/products/" + latte + "/image")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerA)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(body.build())
                .exchange());

        Map<String, Object> product = product(menu("shop-a", "?locale=th"), latte);

        assertThat(product)
                .containsEntry("imageUrl", uploaded.get("imageUrl"))
                .containsEntry("thumbnailUrl", uploaded.get("thumbnailUrl"));
        assertThat((String) product.get("imageUrl")).contains("/t_product_1200/");
        assertThat(product(menu("shop-a", "?locale=th"), mocha)).doesNotContainKey("imageUrl");
    }

    @Test
    void response_isNotCachedByBrowsersOrProxies() {
        raw("shop-a", "?locale=th").expectStatus().isOk().expectHeader().valueEquals("Cache-Control", "no-cache");
    }

    // ---------------------------------------------------------------- visibility (Q1)

    @Test
    void unknownSlug_notFound() {
        expectError(raw("no-such-shop", ""), 404, "ER-000-004");
    }

    @Test
    void q1_unpublishedOrUnverifiedShop_notPublished() {
        jdbc.sql("UPDATE companies SET is_published = FALSE WHERE id = :id")
                .param("id", shopA)
                .update();
        expectError(raw("shop-a", "?locale=th"), 404, "ER-002-005");
        assertThat(redis.keys("c:" + shopA + ":menu:*:*")).isEmpty();

        jdbc.sql("UPDATE companies SET is_published = TRUE, status = 'PENDING_VERIFICATION' WHERE id = :id")
                .param("id", shopB)
                .update();
        expectError(raw("shop-b", "?locale=th"), 404, "ER-002-005");
    }

    @Test
    void q1_suspendedShop_forbidden_evenWhenMenuIsCached() {
        menu("shop-a", "?locale=th");
        jdbc.sql("UPDATE companies SET status = 'SUSPENDED' WHERE id = :id")
                .param("id", shopA)
                .update();
        redis.delete("c:" + shopA + ":status");

        String body = raw("shop-a", "?locale=th")
                .expectStatus()
                .isForbidden()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertThat(body).contains("ER-002-004").doesNotContain("ลาเต้");
    }

    // ---------------------------------------------------------------- tenant isolation

    @Test
    void menuOfShopA_neverContainsShopB_andCacheKeysAreSeparate() {
        long bCategory = category(shopB, "SECRET-B-CAT");
        long bProduct = product(shopB, bCategory, "SECRET-B-PRODUCT");

        String a = raw("shop-a", "?locale=th")
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        String b = raw("shop-b", "?locale=th")
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        String aAgain = raw("shop-a", "?locale=th")
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertThat(dataPart(a)).isEqualTo(dataPart(aAgain));
        assertThat(a).doesNotContain("SECRET-B").doesNotContain("\"id\":" + bProduct + ",");
        assertThat(b).contains("SECRET-B-PRODUCT").doesNotContain("ลาเต้");
        assertThat(redis.keys("c:*:menu:*:th"))
                .containsExactlyInAnyOrder("c:" + shopA + ":menu:0:th", "c:" + shopB + ":menu:0:th");
    }

    // ---------------------------------------------------------------- cache

    @Test
    void cache_isServedUntilTheVersionChanges_andHasTtl() {
        menu("shop-a", "?locale=th");
        String key = "c:" + shopA + ":menu:0:th";
        assertThat(redis.getExpire(key)).isPositive().isLessThanOrEqualTo(600);

        // A change that skips the service is not seen: the cached copy is used.
        jdbc.sql("UPDATE products SET name = 'แก้ตรง' WHERE id = :id")
                .param("id", latte)
                .update();
        assertThat(product(menu("shop-a", "?locale=th"), latte)).containsEntry("name", "ลาเต้");

        bumpVersion(shopA);
        assertThat(product(menu("shop-a", "?locale=th"), latte)).containsEntry("name", "แก้ตรง");
    }

    @Test
    void invalidation_productEditAvailabilityAndDelete_seenOnNextRequest() {
        menu("shop-a", "?locale=th");

        Map<String, Object> current = data(call(HttpMethod.GET, ownerA, "/admin/catalog/products/" + latte, null));
        ok(call(
                HttpMethod.PUT,
                ownerA,
                "/admin/catalog/products/" + latte,
                Map.of(
                        "categoryId",
                        coffee,
                        "name",
                        "ลาเต้ใหม่",
                        "priceSatang",
                        6500,
                        "version",
                        current.get("version"))));
        assertThat(product(menu("shop-a", "?locale=th"), latte))
                .containsEntry("name", "ลาเต้ใหม่")
                .containsEntry("priceSatang", 6500);

        ok(call(
                HttpMethod.PATCH,
                employeeA,
                "/admin/catalog/products/" + mocha + "/availability",
                Map.of("available", false)));
        assertThat(product(menu("shop-a", "?locale=th"), mocha)).containsEntry("orderable", false);

        ok(call(HttpMethod.DELETE, ownerA, "/admin/catalog/products/" + mocha, null));
        assertThat(productIds(menu("shop-a", "?locale=th"))).doesNotContain((int) mocha);
    }

    @Test
    void invalidation_categoryToggleAndReorder_seenOnNextRequest() {
        menu("shop-a", "?locale=en");

        ok(call(HttpMethod.PUT, ownerA, "/admin/catalog/categories/order", Map.of("ids", List.of(cakes, coffee))));
        assertThat(list(menu("shop-a", "?locale=en"), "categories"))
                .extracting(c -> c.get("id"))
                .containsExactly((int) cakes, (int) coffee);

        ok(call(HttpMethod.PUT, ownerA, "/admin/catalog/categories/" + cakes, Map.of("name", "เค้ก", "active", false)));
        assertThat(list(menu("shop-a", "?locale=en"), "categories"))
                .extracting(c -> c.get("id"))
                .containsExactly((int) coffee);
    }

    @Test
    void invalidation_bulkAndOptionGroups_seenOnNextRequest() {
        menu("shop-a", "?locale=th");

        ok(call(
                HttpMethod.POST,
                ownerA,
                "/admin/catalog/products/bulk",
                Map.of("ids", List.of(mocha), "action", "MOVE", "categoryId", cakes)));
        assertThat(list(list(menu("shop-a", "?locale=th"), "categories").get(1), "products"))
                .extracting(p -> p.get("id"))
                .contains((int) mocha);

        int version = (Integer) data(call(HttpMethod.GET, ownerA, "/admin/catalog/products/" + latte, null))
                .get("version");
        ok(call(
                HttpMethod.PUT,
                ownerA,
                "/admin/catalog/products/" + latte + "/option-groups",
                Map.of(
                        "version",
                        version,
                        "groups",
                        List.of(Map.of(
                                "name",
                                "ขนาด",
                                "minSelect",
                                0,
                                "maxSelect",
                                1,
                                "options",
                                List.of(Map.of("name", "ใหญ่", "priceDeltaSatang", 1000)))))));
        assertThat(list(product(menu("shop-a", "?locale=th"), latte), "optionGroups"))
                .extracting(g -> g.get("name"))
                .containsExactly("ขนาด");
    }

    // BR-S8 + design §2.4 step 4: only a change between "sold out" and "in stock" touches the menu.
    @Test
    void invalidation_stock_onlyWhenSoldOutFlips() {
        menu("shop-a", "?locale=th");
        String before = menuVersion(shopA);

        ok(call(
                HttpMethod.POST,
                ownerA,
                "/admin/stock/" + cheesecake + "/adjust",
                Map.of("type", "RESTOCK", "quantity", 2)));
        assertThat(menuVersion(shopA)).isEqualTo(before);

        ok(call(
                HttpMethod.POST,
                ownerA,
                "/admin/stock/" + cheesecake + "/adjust",
                Map.of("type", "ADJUST", "quantity", -5, "note", "นับใหม่")));
        assertThat(product(menu("shop-a", "?locale=th"), cheesecake)).containsEntry("soldOut", true);

        ok(call(
                HttpMethod.POST,
                ownerA,
                "/admin/stock/" + cheesecake + "/adjust",
                Map.of("type", "RESTOCK", "quantity", 1)));
        assertThat(product(menu("shop-a", "?locale=th"), cheesecake)).containsEntry("soldOut", false);
    }

    // design §5 / C7: a request that read the old rows while the catalog changed must not keep the old menu.
    @Test
    void race_buildThatOverlapsAChange_doesNotLeaveStaleMenu() {
        MenuDto stale = menuCache.get(shopA, "th", () -> {
            MenuDto old = menuService.build(shopA, "th");
            // The admin change commits and bumps the version while this slow build is still running.
            Map<String, Object> current = data(call(HttpMethod.GET, ownerA, "/admin/catalog/products/" + latte, null));
            ok(call(
                    HttpMethod.PUT,
                    ownerA,
                    "/admin/catalog/products/" + latte,
                    Map.of(
                            "categoryId",
                            coffee,
                            "name",
                            "ลาเต้ใหม่",
                            "priceSatang",
                            5000,
                            "version",
                            current.get("version"))));
            return old;
        });
        assertThat(stale.categories().getFirst().products().getFirst().name()).isEqualTo("ลาเต้");

        assertThat(product(menu("shop-a", "?locale=th"), latte)).containsEntry("name", "ลาเต้ใหม่");
    }

    // design §5: Redis down means reading the database on every request, never an error.
    @Test
    void redisDown_menuIsBuiltFromTheDatabase() {
        LettuceConnectionFactory dead = DeadRedis.connectionFactory();
        try {
            MenuCache offline = new MenuCache(new StringRedisTemplate(dead), json, props);
            MenuDto menu = offline.get(shopA, "th", () -> menuService.build(shopA, "th"));
            assertThat(menu.categories()).hasSize(2);
            org.springframework.transaction.support.TransactionTemplate tx =
                    new org.springframework.transaction.support.TransactionTemplate(txManager);
            tx.executeWithoutResult(s -> offline.invalidateAfterCommit(shopA));
        } finally {
            dead.destroy();
        }
    }

    @Test
    void brokenCacheEntry_isRebuilt() {
        redis.opsForValue().set("c:" + shopA + ":menu:0:th", "{not json", java.time.Duration.ofMinutes(1));
        assertThat(list(menu("shop-a", "?locale=th"), "categories")).hasSize(2);
    }

    @Autowired
    org.springframework.transaction.PlatformTransactionManager txManager;

    // ---------------------------------------------------------------- helpers

    // The request id differs per response; the menu itself must not.
    private static String dataPart(String body) {
        return body.substring(body.indexOf("\"data\""), body.indexOf("\"requestId\""));
    }

    private void bumpVersion(long shop) {
        redis.opsForValue().increment("c:" + shop + ":menu:ver");
    }

    private RestTestClient.ResponseSpec raw(String slug, String query) {
        return http.get().uri("/api/v1/public/shops/" + slug + "/menu" + query).exchange();
    }

    private RestTestClient.ResponseSpec withLanguage(String query, String acceptLanguage) {
        return http.get()
                .uri("/api/v1/public/shops/shop-a/menu" + query)
                .header(HttpHeaders.ACCEPT_LANGUAGE, acceptLanguage)
                .exchange();
    }

    private Map<String, Object> menu(String slug, String query) {
        return data(raw(slug, query));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> map, String key) {
        return (List<Map<String, Object>>) map.get(key);
    }

    private static Map<String, Object> product(Map<String, Object> menu, long id) {
        return list(menu, "categories").stream()
                .flatMap(c -> list(c, "products").stream())
                .filter(p -> ((Number) p.get("id")).longValue() == id)
                .findFirst()
                .orElseThrow(() -> new AssertionError("product " + id + " not in menu"));
    }

    private static List<Object> productIds(Map<String, Object> menu) {
        return list(menu, "categories").stream()
                .flatMap(c -> list(c, "products").stream())
                .map(p -> p.get("id"))
                .toList();
    }
}
