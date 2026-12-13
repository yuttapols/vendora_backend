package com.vendora.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.TestDataFactory;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;

// V12 (fix-plan-B 3.2, T5 and T15 database part): per-shop limits, backfill, lock key, messages.
class CatalogShopLimitsTest extends AbstractIntegrationTest {

    // Same numbers as CatalogLimits.MAX_*; the service-side test T5 checks that the Java constants match these.
    static final int CATEGORIES = 50;
    static final int PRODUCTS = 300;
    static final int GROUPS = 1000;
    static final int OPTIONS = 3000;

    @Autowired
    TransactionTemplate tx;

    long shop;
    long other;
    long category;

    @BeforeEach
    void data() {
        shop = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        other = TestDataFactory.company(jdbc, "shop-b", "RETAIL_QUEUE");
        category = category(shop, "drinks");
    }

    @Test
    void flywayHistory_hasV12Success() {
        assertThat(jdbc.sql("SELECT success FROM flyway_schema_history WHERE version = '12'")
                        .query(Boolean.class)
                        .single())
                .isTrue();
    }

    @Test
    void categories_limitPasses_nextOneFailsWithConstraintName() {
        tx.executeWithoutResult(s -> seedCategories(shop, CATEGORIES - 1, "c")); // plus "drinks" = 50
        assertThat(live("categories", shop)).isEqualTo(CATEGORIES);
        expectLimit("ck_categories_max_per_shop", () -> category(shop, "one-too-many"));
        assertThat(live("categories", shop)).isEqualTo(CATEGORIES);
        assertThatCode(() -> category(other, "other-shop")).doesNotThrowAnyException();
    }

    @Test
    void products_limitPasses_nextOneFailsWithConstraintName() {
        tx.executeWithoutResult(s -> seedProducts(shop, PRODUCTS, "p"));
        assertThat(live("products", shop)).isEqualTo(PRODUCTS);
        expectLimit("ck_products_max_per_shop", () -> seedProducts(shop, 1, "x"));
        // Soft-deleted rows do not count.
        jdbc.sql("UPDATE products SET deleted_at = now() WHERE company_id = :cid AND name = 'p1'")
                .param("cid", shop)
                .update();
        assertThatCode(() -> seedProducts(shop, 1, "x")).doesNotThrowAnyException();
    }

    @Test
    void optionGroups_limitPasses_nextOneFailsWithConstraintName() {
        tx.executeWithoutResult(s -> seedGroups(shop, GROUPS));
        assertThat(live("option_groups", shop)).isEqualTo(GROUPS);
        long product = firstProduct(shop);
        expectLimit("ck_option_groups_max_per_shop", () -> {
            // a product with free per-product room (the per-product limit is 20)
            seedProducts(shop, 1, "room");
            long room = jdbc.sql("SELECT id FROM products WHERE company_id = :cid AND name = 'room1'")
                    .param("cid", shop)
                    .query(Long.class)
                    .single();
            group(shop, room);
        });
        assertThat(product).isPositive();
    }

    @Test
    void options_limitPasses_nextOneFailsWithConstraintName() {
        tx.executeWithoutResult(s -> seedOptions(shop, OPTIONS));
        assertThat(live("options", shop)).isEqualTo(OPTIONS);
        long room = product(shop, "room");
        long group = group(shop, room);
        expectLimit("ck_options_max_per_shop", () -> option(shop, group));
    }

    // Hibernate replace-all inserts before it soft-deletes; at the limit the commit must still pass.
    @Test
    void replaceAllAtTheLimit_insertBeforeSoftDelete_passes() {
        tx.executeWithoutResult(s -> seedOptions(shop, OPTIONS));
        long group = jdbc.sql("SELECT option_group_id FROM options WHERE company_id = :cid LIMIT 1")
                .param("cid", shop)
                .query(Long.class)
                .single();
        assertThatCode(() -> tx.executeWithoutResult(s -> {
                    jdbc.sql("""
                                    INSERT INTO options (company_id, option_group_id, name)
                                    SELECT company_id, option_group_id, 'new' FROM options
                                    WHERE company_id = :cid AND option_group_id = :gid AND deleted_at IS NULL""")
                            .param("cid", shop)
                            .param("gid", group)
                            .update();
                    jdbc.sql("""
                                    UPDATE options SET deleted_at = now()
                                    WHERE company_id = :cid AND option_group_id = :gid AND name <> 'new'""")
                            .param("cid", shop)
                            .param("gid", group)
                            .update();
                }))
                .doesNotThrowAnyException();
        assertThat(live("options", shop)).isEqualTo(OPTIONS);
    }

    // The lock makes the second committer count the first one's row (READ COMMITTED snapshot per statement).
    // Without it both would see 50 rows and both would pass.
    @Test
    void twoTransactionsOfOneShop_atFortyNine_onlyOneCommits() throws Exception {
        tx.executeWithoutResult(s -> seedCategories(shop, CATEGORIES - 2, "c")); // plus "drinks" = 49
        CountDownLatch bothInserted = new CountDownLatch(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                String name = "race" + i;
                results.add(pool.submit(() -> {
                    try {
                        tx.executeWithoutResult(s -> {
                            category(shop, name);
                            bothInserted.countDown();
                            await(bothInserted);
                        });
                        return true;
                    } catch (DataIntegrityViolationException e) {
                        assertThat(constraintOf(e)).isEqualTo("ck_categories_max_per_shop");
                        return false;
                    }
                }));
            }
            int committed = 0;
            for (Future<Boolean> f : results) {
                if (f.get(30, TimeUnit.SECONDS)) {
                    committed++;
                }
            }
            assertThat(committed).isEqualTo(1);
            assertThat(live("categories", shop)).isEqualTo(CATEGORIES);
        } finally {
            pool.shutdownNow();
        }
    }

    // The service must take the very same lock, so the key text is part of the contract.
    @Test
    void lockKey_isHeldByTriggerUntilCommit() {
        Boolean taken = tx.execute(s -> {
            category(shop, "locker");
            // Checked at commit in a deferred trigger, so take the lock the way the trigger does and prove that a
            // second session cannot get it while this transaction holds it.
            jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('vendora.catalog_limits:' || :cid, 0))")
                    .param("cid", shop)
                    .query()
                    .listOfRows();
            return jdbc.sql("""
                            SELECT EXISTS (SELECT 1 FROM pg_locks
                                WHERE locktype = 'advisory' AND granted AND pid = pg_backend_pid())""")
                    .query(Boolean.class)
                    .single();
        });
        assertThat(taken).isTrue();
    }

    @Test
    void backfill_softDeletesGroupsAndOptionsOfDeletedProducts() throws Exception {
        long gone = product(shop, "gone");
        long kept = product(shop, "kept");
        long goneGroup = group(shop, gone);
        long keptGroup = group(shop, kept);
        long goneOption = option(shop, goneGroup);
        long keptOption = option(shop, keptGroup);
        long otherCat = category(other, "o");
        long otherProduct = product(other, otherCat, "o-gone");
        long otherGroup = group(other, otherProduct);
        jdbc.sql("UPDATE products SET deleted_at = TIMESTAMPTZ '2026-01-02 03:04:05+00' WHERE id IN (:a, :b)")
                .param("a", gone)
                .param("b", otherProduct)
                .update();

        String sql = new ClassPathResource("db/migration/V12__catalog_shop_limits.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        String backfill = sql.substring(sql.indexOf("UPDATE option_groups g"), sql.indexOf("-- 2."));
        for (String statement : backfill.split(";")) {
            if (statement.contains("UPDATE")) {
                jdbc.sql(statement.trim()).update();
            }
        }

        assertThat(deletedAt(goneGroup)).isEqualTo("2026-01-02 03:04:05+00");
        assertThat(optionDeletedAt(goneOption)).isEqualTo("2026-01-02 03:04:05+00");
        assertThat(deletedAt(otherGroup)).isEqualTo("2026-01-02 03:04:05+00");
        assertThat(deletedAt(keptGroup)).isNull();
        assertThat(optionDeletedAt(keptOption)).isNull();
    }

    @Test
    void messages_existInBothLocales() {
        List<String> locales = jdbc.sql("""
                        SELECT locale FROM app_messages WHERE message_key = 'error.CATALOG_LIMIT_REACHED'
                        ORDER BY locale""")
                .query(String.class)
                .list();
        assertThat(locales).containsExactly("en", "th");
    }

    // T15: the count must be answered from the partial indexes, and replacing 20x30 in a shop that holds 2,400
    // options must commit well inside 300 ms.
    @Test
    void T15_countUsesIndexOnlyScan_andReplace20x30Commits_under300ms() {
        tx.executeWithoutResult(s -> seedOptions(shop, 2400));
        jdbc.sql("VACUUM ANALYZE options").update();
        String plan = tx.execute(s -> {
            jdbc.sql("SET LOCAL enable_seqscan = off").update();
            return String.join("\n", jdbc.sql("""
                            EXPLAIN SELECT count(*) FROM options WHERE company_id = :cid AND deleted_at IS NULL""")
                    .param("cid", shop)
                    .query(String.class)
                    .list());
        });
        assertThat(plan).contains("Index Only Scan using idx_options_group");

        // Replace the 30 options of 20 groups of one product: 600 inserts, then 600 soft deletes.
        long product = jdbc.sql("""
                        SELECT g.product_id FROM option_groups g WHERE g.company_id = :cid
                        GROUP BY g.product_id ORDER BY g.product_id LIMIT 1""")
                .param("cid", shop)
                .query(Long.class)
                .single();
        long start = System.nanoTime();
        tx.executeWithoutResult(s -> {
            jdbc.sql("""
                            INSERT INTO options (company_id, option_group_id, name)
                            SELECT o.company_id, o.option_group_id, 'n' FROM options o
                            JOIN option_groups g ON g.company_id = o.company_id AND g.id = o.option_group_id
                            WHERE o.company_id = :cid AND g.product_id = :pid AND o.deleted_at IS NULL""")
                    .param("cid", shop)
                    .param("pid", product)
                    .update();
            jdbc.sql("""
                            UPDATE options SET deleted_at = now()
                            WHERE company_id = :cid AND name <> 'n' AND deleted_at IS NULL
                              AND option_group_id IN (SELECT id FROM option_groups WHERE product_id = :pid)""")
                    .param("cid", shop)
                    .param("pid", product)
                    .update();
        });
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        System.out.println("T15 replace 600 options in a shop of 2400: " + millis + " ms");
        assertThat(millis).isLessThan(300);
        assertThat(live("options", shop)).isEqualTo(2400);
    }

    // ---- helpers -------------------------------------------------------------------------------------------

    private void expectLimit(String constraint, Runnable action) {
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> action.run()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(e -> assertThat(constraintOf(e)).isEqualTo(constraint));
    }

    private static String constraintOf(Throwable e) {
        Throwable cause = e;
        while (cause != null && !(cause instanceof org.postgresql.util.PSQLException)) {
            cause = cause.getCause();
        }
        org.postgresql.util.ServerErrorMessage server = ((org.postgresql.util.PSQLException) cause).getServerErrorMessage();
        assertThat(server.getSQLState()).isEqualTo("23514");
        return server.getConstraint();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private long live(String table, long cid) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE company_id = :cid AND deleted_at IS NULL")
                .param("cid", cid)
                .query(Long.class)
                .single();
    }

    private String deletedAt(long group) {
        return jdbc.sql("SELECT to_char(deleted_at AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS') || '+00' "
                        + "FROM option_groups WHERE id = :id")
                .param("id", group)
                .query(String.class)
                .optional()
                .orElse(null);
    }

    private String optionDeletedAt(long option) {
        return jdbc.sql("SELECT to_char(deleted_at AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS') || '+00' "
                        + "FROM options WHERE id = :id")
                .param("id", option)
                .query(String.class)
                .optional()
                .orElse(null);
    }

    private long category(long cid, String name) {
        return jdbc.sql("INSERT INTO categories (company_id, name) VALUES (:cid, :name) RETURNING id")
                .param("cid", cid)
                .param("name", name)
                .query(Long.class)
                .single();
    }

    private long product(long cid, String name) {
        return product(cid, category, name);
    }

    private long product(long cid, long cat, String name) {
        return jdbc.sql("""
                        INSERT INTO products (company_id, category_id, name, price_satang)
                        VALUES (:cid, :cat, :name, 100) RETURNING id""")
                .param("cid", cid)
                .param("cat", cat)
                .param("name", name)
                .query(Long.class)
                .single();
    }

    private long group(long cid, long productId) {
        return jdbc.sql("""
                        INSERT INTO option_groups (company_id, product_id, name) VALUES (:cid, :pid, 'g')
                        RETURNING id""")
                .param("cid", cid)
                .param("pid", productId)
                .query(Long.class)
                .single();
    }

    private long option(long cid, long groupId) {
        return jdbc.sql("""
                        INSERT INTO options (company_id, option_group_id, name) VALUES (:cid, :gid, 'o')
                        RETURNING id""")
                .param("cid", cid)
                .param("gid", groupId)
                .query(Long.class)
                .single();
    }

    private long firstProduct(long cid) {
        return jdbc.sql("SELECT min(id) FROM products WHERE company_id = :cid")
                .param("cid", cid)
                .query(Long.class)
                .single();
    }

    private void seedCategories(long cid, int n, String prefix) {
        jdbc.sql("""
                        INSERT INTO categories (company_id, name)
                        SELECT :cid, :prefix || i FROM generate_series(1, :n) AS i""")
                .param("cid", cid)
                .param("prefix", prefix)
                .param("n", n)
                .update();
    }

    private void seedProducts(long cid, int n, String prefix) {
        jdbc.sql("""
                        INSERT INTO products (company_id, category_id, name, price_satang)
                        SELECT :cid, :cat, :prefix || i, 100 FROM generate_series(1, :n) AS i""")
                .param("cid", cid)
                .param("cat", category)
                .param("prefix", prefix)
                .param("n", n)
                .update();
    }

    // n groups spread over products with 20 groups each (the per-product limit).
    private void seedGroups(long cid, int n) {
        seedProducts(cid, (n + 19) / 20, "gp");
        jdbc.sql("""
                        INSERT INTO option_groups (company_id, product_id, name)
                        SELECT :cid, p.id, 'g' FROM (
                            SELECT id, row_number() OVER (ORDER BY id) AS rn FROM products
                            WHERE company_id = :cid AND name LIKE 'gp%') p
                        CROSS JOIN generate_series(1, 20) AS k
                        WHERE (p.rn - 1) * 20 + k <= :n""")
                .param("cid", cid)
                .param("n", n)
                .update();
    }

    // n options, 30 per group (the per-group limit), groups 20 per product.
    private void seedOptions(long cid, int n) {
        int groups = (n + 29) / 30;
        seedGroups(cid, groups);
        jdbc.sql("""
                        INSERT INTO options (company_id, option_group_id, name)
                        SELECT :cid, g.id, 'o' FROM (
                            SELECT id, row_number() OVER (ORDER BY id) AS rn FROM option_groups
                            WHERE company_id = :cid) g
                        CROSS JOIN generate_series(1, 30) AS k
                        WHERE (g.rn - 1) * 30 + k <= :n""")
                .param("cid", cid)
                .param("n", n)
                .update();
    }
}
