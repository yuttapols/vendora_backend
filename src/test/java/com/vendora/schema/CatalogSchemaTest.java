package com.vendora.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.TestDataFactory;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;

// V9-V11 (schema.md §4): soft delete of options, limits per product, live category, stock history rules.
class CatalogSchemaTest extends AbstractIntegrationTest {

    @Autowired
    TransactionTemplate tx;

    long shop;
    long category;
    long product;

    @BeforeEach
    void data() {
        shop = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        category = insert("INSERT INTO categories (company_id, name) VALUES (:cid, 'drinks') RETURNING id");
        product = insert("""
                INSERT INTO products (company_id, category_id, name, price_satang, track_stock)
                VALUES (:cid, :cat, 'latte', 6000, TRUE) RETURNING id""");
    }

    @Test
    void flywayHistory_hasV11Success() {
        assertThat(jdbc.sql("SELECT success FROM flyway_schema_history WHERE version = '11'")
                        .query(Boolean.class)
                        .single())
                .isTrue();
    }

    @Test
    void namedConstraintsAndIndexesExist() {
        List<String> names = jdbc.sql("SELECT conname FROM pg_constraint")
                .query(String.class)
                .list();
        List<String> indexes = jdbc.sql("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'")
                .query(String.class)
                .list();
        assertThat(names).contains("products_stock_qty_check", "ck_products_stock_qty_max", "ck_stock_mv_sign");
        assertThat(indexes)
                .contains(
                        "uq_categories_name",
                        "uq_products_sku",
                        "idx_stock_mv_company_time",
                        "idx_stock_mv_product_time",
                        "idx_stock_mv_reason_time")
                .doesNotContain("idx_stock_mv_time");
    }

    @Test
    void BR_P5_softDeletedOptionStaysReferencedByOrder() {
        long group = group(product);
        long option = option(group);
        jdbc.sql("UPDATE options SET deleted_at = now() WHERE id = :id")
                .param("id", option)
                .update();
        jdbc.sql("UPDATE option_groups SET deleted_at = now() WHERE id = :id")
                .param("id", group)
                .update();
        assertThat(jdbc.sql("SELECT count(*) FROM options WHERE id = :id AND deleted_at IS NOT NULL")
                        .param("id", option)
                        .query(Long.class)
                        .single())
                .isEqualTo(1);
    }

    @Test
    void Q11_twentyOneLiveGroups_failAtCommit() {
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
                    for (int i = 0; i < 21; i++) {
                        group(product);
                    }
                }))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(count("option_groups")).isZero();
    }

    @Test
    void Q11_replaceAtTheLimit_insertBeforeSoftDelete_passes() {
        tx.executeWithoutResult(s -> {
            for (int i = 0; i < 20; i++) {
                group(product);
            }
        });
        assertThatCode(() -> tx.executeWithoutResult(s -> {
                    group(product);
                    jdbc.sql(
                                    "UPDATE option_groups SET deleted_at = now() WHERE id = (SELECT min(id) FROM option_groups)")
                            .update();
                }))
                .doesNotThrowAnyException();
    }

    @Test
    void Q11_thirtyOneLiveOptions_failAtCommit() {
        long group = group(product);
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
                    for (int i = 0; i < 31; i++) {
                        option(group);
                    }
                }))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void liveProduct_needsLiveCategory() {
        jdbc.sql("UPDATE categories SET deleted_at = now() WHERE id = :id")
                .param("id", category)
                .update();
        assertThatThrownBy(() -> insert("""
                        INSERT INTO products (company_id, category_id, name, price_satang)
                        VALUES (:cid, :cat, 'mocha', 6000) RETURNING id""")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatCode(() -> insert("""
                        INSERT INTO products (company_id, category_id, name, price_satang, deleted_at)
                        VALUES (:cid, :cat, 'old', 6000, now()) RETURNING id""")).doesNotThrowAnyException();
    }

    @Test
    void BR_S6_movementRules() {
        assertThatThrownBy(() -> movement(-1, "RESTOCK", null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> movement(-1, "ADJUST", " ")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> movement(-1, "ORDER_ACCEPTED", null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatCode(() -> movement(3, "RESTOCK", null)).doesNotThrowAnyException();
        assertThatCode(() -> movement(-1, "ADJUST", "broken cup")).doesNotThrowAnyException();
    }

    @Test
    void stockQty_atMostOneMillion() {
        assertThatThrownBy(() -> jdbc.sql("UPDATE products SET stock_qty = 1000001 WHERE id = :id")
                        .param("id", product)
                        .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // BR-S5: the history is append-only for the application role.
    @Test
    void appRole_canInsertButNotRewriteStockHistory() {
        assertThat(privilege("stock_movements", "INSERT")).isTrue();
        assertThat(privilege("stock_movements", "SELECT")).isTrue();
        assertThat(privilege("stock_movements", "UPDATE")).isFalse();
        assertThat(privilege("stock_movements", "DELETE")).isFalse();
        assertThat(privilege("products", "UPDATE")).isTrue();
    }

    private boolean privilege(String table, String privilege) {
        return jdbc.sql("SELECT has_table_privilege('vendora_app', :t, :p)")
                .param("t", table)
                .param("p", privilege)
                .query(Boolean.class)
                .single();
    }

    private void movement(int change, String reason, String note) {
        jdbc.sql("""
                        INSERT INTO stock_movements (company_id, product_id, qty_change, qty_after, reason, note)
                        VALUES (:cid, :pid, :change, 5, :reason, :note)
                        """)
                .param("cid", shop)
                .param("pid", product)
                .param("change", change)
                .param("reason", reason)
                .param("note", note)
                .update();
    }

    private long group(long productId) {
        return jdbc.sql("""
                        INSERT INTO option_groups (company_id, product_id, name) VALUES (:cid, :pid, 'size')
                        RETURNING id""")
                .param("cid", shop)
                .param("pid", productId)
                .query(Long.class)
                .single();
    }

    private long option(long group) {
        return jdbc.sql("""
                        INSERT INTO options (company_id, option_group_id, name) VALUES (:cid, :gid, 'L')
                        RETURNING id""")
                .param("cid", shop)
                .param("gid", group)
                .query(Long.class)
                .single();
    }

    private long insert(String sql) {
        var spec = jdbc.sql(sql).param("cid", shop);
        if (sql.contains(":cat")) {
            spec = spec.param("cat", category);
        }
        return spec.query(Long.class).single();
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }
}
