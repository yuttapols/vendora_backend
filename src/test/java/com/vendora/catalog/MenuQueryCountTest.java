package com.vendora.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.CatalogTestSupport;
import com.vendora.support.QueryCounter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

// design §3 item 3, §6 2.5 and doc 12 §5: at most 4 queries on a cache miss and none on a hit.
// Counted at the JDBC level because the menu reads through JdbcClient, which Hibernate statistics do not see.
@Import(QueryCounter.Config.class)
class MenuQueryCountTest extends CatalogTestSupport {

    @Autowired
    QueryCounter queries;

    @BeforeEach
    void bigMenu() {
        // 10 categories, 120 products, each with 2 option groups of 3 options and an image (design §5 p95 shop).
        for (int c = 0; c < 10; c++) {
            long category = category(shopA, "หมวด " + c);
            for (int p = 0; p < 12; p++) {
                long product = product(shopA, category, "สินค้า " + c + "-" + p);
                long image = jdbc.sql("""
                                INSERT INTO images (company_id, kind, public_id, type, asset_folder, version, format,
                                                    bytes, width, height, created_by_type)
                                VALUES (:cid, 'PRODUCT', :pid, 'upload', 'vendora/dev/public/' || :cid || '/products', 1, 'jpg',
                                        1, 1, 1, 'STAFF')
                                RETURNING id""")
                        .param("cid", shopA)
                        .param("pid", "img" + product)
                        .query(Long.class)
                        .single();
                jdbc.sql("UPDATE products SET image_id = :img WHERE id = :id")
                        .param("img", image)
                        .param("id", product)
                        .update();
                for (int g = 0; g < 2; g++) {
                    long group = jdbc.sql("""
                                    INSERT INTO option_groups (company_id, product_id, name, min_select, max_select, sort_order)
                                    VALUES (:cid, :pid, :name, 0, 1, :g) RETURNING id""")
                            .param("cid", shopA)
                            .param("pid", product)
                            .param("name", "กลุ่ม " + g)
                            .param("g", g)
                            .query(Long.class)
                            .single();
                    for (int o = 0; o < 3; o++) {
                        jdbc.sql("""
                                        INSERT INTO options (company_id, option_group_id, name, price_delta_satang, sort_order)
                                        VALUES (:cid, :g, :name, 0, :o)""")
                                .param("cid", shopA)
                                .param("g", group)
                                .param("name", "ตัวเลือก " + o)
                                .param("o", o)
                                .update();
                    }
                }
            }
        }
    }

    @Test
    void menu_atMost4QueriesOnMiss_andNoneOnHit() {
        // Warm the slug and status caches; they are not part of the menu.
        get().expectStatus().isOk();
        redis.opsForValue().increment("c:" + shopA + ":menu:ver");

        queries.reset();
        String body = get().expectStatus()
                .isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        assertThat(queries.statements).as("queries on a cache miss").hasSizeLessThanOrEqualTo(4);
        assertThat(body).contains("สินค้า 9-11").contains("t_product_400");

        queries.reset();
        get().expectStatus().isOk();
        assertThat(queries.statements).as("queries on a cache hit").isEmpty();

        // Guards the counter itself: the warm-up request above did run SQL on a request thread.
        queries.reset();
        redis.opsForValue().increment("c:" + shopA + ":menu:ver");
        get().expectStatus().isOk();
        assertThat(queries.statements).as("counter sees request threads").isNotEmpty();
    }

    // T13 over HTTP: 20 concurrent misses of one shop and locale run the 4 queries once and get the same menu.
    @Test
    void t13_concurrentMisses_buildOnce() throws Exception {
        get().expectStatus().isOk();
        redis.opsForValue().increment("c:" + shopA + ":menu:ver");
        queries.reset();
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(20);
        java.util.List<java.util.concurrent.Future<String>> bodies = new java.util.ArrayList<>();
        try {
            for (int i = 0; i < 20; i++) {
                bodies.add(pool.submit(() -> {
                    start.await();
                    String body = get().expectStatus()
                            .isOk()
                            .expectBody(String.class)
                            .returnResult()
                            .getResponseBody();
                    return body.substring(body.indexOf("\"data\""), body.indexOf("\"requestId\""));
                }));
            }
            start.countDown();
            java.util.Set<String> distinct = new java.util.HashSet<>();
            for (var f : bodies) {
                distinct.add(f.get());
            }
            assertThat(distinct).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(queries.statements).as("queries for 20 concurrent misses").hasSizeLessThanOrEqualTo(4);
    }

    // T7 (fix-plan-B §2): the largest menu the limits allow, every text at full length in Thai, with images.
    @Test
    void t7_menuAtEveryLimit_fitsTheCacheLimit_andKeepsTheQueryBudget() {
        seedFullShop(shopB);
        for (String locale : java.util.List.of("th", "en")) {
            String uri = "/api/v1/public/shops/shop-b/menu?locale=" + locale;
            // Warms the slug and status caches (not part of the menu), then forces a miss.
            http.get().uri(uri).exchange().expectStatus().isOk();
            redis.opsForValue().increment("c:" + shopB + ":menu:ver");

            queries.reset();
            long started = System.nanoTime();
            String body = http.get()
                    .uri(uri)
                    .exchange()
                    .expectStatus()
                    .isOk()
                    .expectBody(String.class)
                    .returnResult()
                    .getResponseBody();
            long buildMillis = (System.nanoTime() - started) / 1_000_000;
            assertThat(queries.statements).as("miss " + locale).hasSizeLessThanOrEqualTo(4);

            String cached = redis.opsForValue().get("c:" + shopB + ":menu:" + locale);
            assertThat(cached).as("cached " + locale).isNotNull();
            int bytes =
                    cached.substring(cached.indexOf(':') + 1).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            assertThat(bytes).isLessThanOrEqualTo(CatalogLimits.MENU_MAX_CACHE_BYTES);
            assertThat(body).contains("t_product_400");

            queries.reset();
            started = System.nanoTime();
            http.get().uri(uri).exchange().expectStatus().isOk();
            long hitMillis = (System.nanoTime() - started) / 1_000_000;
            assertThat(queries.statements).as("hit " + locale).isEmpty();
            org.slf4j.LoggerFactory.getLogger(MenuQueryCountTest.class)
                    .info(
                            "T7 menu at limits locale={} bytes={} missMillis={} hitMillis={}",
                            locale,
                            bytes,
                            buildMillis,
                            hitMillis);
        }
    }

    // 50 categories, 300 products, 1,000 groups, 3,000 options; names and descriptions at their maximum length
    // in Thai (3 bytes per character in UTF-8), the same text as English so the en menu is as big.
    private void seedFullShop(long shop) {
        String c60 = "ก".repeat(60);
        String c100 = "ข".repeat(100);
        String c500 = "ค".repeat(500);
        jdbc.sql("""
                        INSERT INTO categories (company_id, name, name_en, sort_order)
                        SELECT :cid, :n || g, :n || g, g FROM generate_series(1, 50) g""").param("cid", shop).param("n", c60.substring(2)).update();
        jdbc.sql("""
                        INSERT INTO products (company_id, category_id, name, name_en, description, description_en,
                                              price_satang, sort_order)
                        SELECT :cid, c.id, :name, :name, :desc, :desc, 10000000, g
                          FROM generate_series(0, 299) g
                          JOIN categories c ON c.company_id = :cid AND c.sort_order = g / 6 + 1""").param("cid", shop).param("name", c100).param("desc", c500).update();
        jdbc.sql("""
                        WITH p AS (SELECT id FROM products WHERE company_id = :cid),
                             i AS (INSERT INTO images (company_id, kind, public_id, type, asset_folder, version, format,
                                                       bytes, width, height, created_by_type)
                                   SELECT :cid, 'PRODUCT', 'abcdefghijklmnopqrst' || p.id, 'upload',
                                          'vendora/dev/public/' || :cid || '/products', 1765000000, 'jpg', 1, 1, 1, 'STAFF'
                                     FROM p RETURNING id, public_id)
                        UPDATE products SET image_id = i.id FROM i
                         WHERE products.company_id = :cid AND i.public_id = 'abcdefghijklmnopqrst' || products.id""").param("cid", shop).update();
        jdbc.sql("""
                        INSERT INTO option_groups (company_id, product_id, name, name_en, min_select, max_select, sort_order)
                        SELECT :cid, p.id, :n, :n, 1, 3, g
                          FROM generate_series(1, 1000) g
                          JOIN (SELECT id, row_number() OVER (ORDER BY id) AS rn FROM products WHERE company_id = :cid) p
                            ON p.rn = (g - 1) % 300 + 1""").param("cid", shop).param("n", c60).update();
        jdbc.sql("""
                        INSERT INTO options (company_id, option_group_id, name, name_en, price_delta_satang, sort_order)
                        SELECT :cid, og.id, :n, :n, 10000000, o
                          FROM generate_series(1, 3000) o
                          JOIN (SELECT id, row_number() OVER (ORDER BY id) AS rn FROM option_groups WHERE company_id = :cid) og
                            ON og.rn = (o - 1) % 1000 + 1""").param("cid", shop).param("n", c60).update();
    }

    private org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec get() {
        return http.get().uri("/api/v1/public/shops/shop-a/menu?locale=th").exchange();
    }
}
