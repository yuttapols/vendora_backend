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

    private org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec get() {
        return http.get().uri("/api/v1/public/shops/shop-a/menu?locale=th").exchange();
    }
}
