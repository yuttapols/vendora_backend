package com.vendora.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vendora.support.AbstractIntegrationTest;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class SchemaMigrationTest extends AbstractIntegrationTest {

    @Test
    void migrations_createAllTables() {
        Integer count = jdbc.sql("""
                        SELECT count(*) FROM information_schema.tables
                        WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
                          AND table_name NOT IN ('flyway_schema_history', 'app_messages')
                        """).query(Integer.class).single();
        // V1: 25, V6: images and orphan_images.
        assertThat(count).isEqualTo(27);
    }

    @Test
    void BR_C1_slugCheckRejectsUppercaseAndTooShort() {
        assertThatThrownBy(() -> insertCompany("Ab")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertCompany("Vendora-Coffee")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void compositeFk_rejectsCrossTenantReference() {
        long shopA = insertCompany("shop-a");
        long shopB = insertCompany("shop-b");
        long categoryOfB = jdbc.sql("INSERT INTO categories (company_id, name) VALUES (:cid, 'drinks') RETURNING id")
                .param("cid", shopB)
                .query(Long.class)
                .single();

        assertThatThrownBy(() -> jdbc.sql("""
                                INSERT INTO products (company_id, category_id, name, price_satang)
                                VALUES (:cid, :category, 'latte', 6000)
                                """)
                        .param("cid", shopA)
                        .param("category", categoryOfB)
                        .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void users_superAdminMustHaveNullCompany() {
        long shop = insertCompany("shop-c");
        assertThatThrownBy(() -> insertUser("sa@x.test", "SUPER_ADMIN", shop))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertUser("ac@x.test", "ADMIN_COMPANY", null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void namedConstraintsExist() {
        List<String> names = jdbc.sql("SELECT conname FROM pg_constraint")
                .query(String.class)
                .list();
        List<String> indexes = jdbc.sql("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'")
                .query(String.class)
                .list();
        assertThat(names)
                .contains(
                        "companies_slug_key",
                        "users_email_key",
                        "customers_company_id_phone_key",
                        "customers_company_id_email_key",
                        "products_stock_qty_check",
                        "customers_points_balance_check");
        assertThat(indexes)
                .contains(
                        "uq_categories_name",
                        "uq_products_sku",
                        "uq_tables_name",
                        "uq_bills_open_table",
                        "uq_payments_active_per_bill");
    }

    @Test
    void flywayHistory_hasV1Success() {
        Boolean success = jdbc.sql("SELECT success FROM flyway_schema_history WHERE version = '1'")
                .query(Boolean.class)
                .single();
        assertThat(success).isTrue();
    }

    @Test
    void appRole_cannotRunDdl() throws SQLException {
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), "vendora_app", "vendora_app_test");
                var statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.execute("CREATE TABLE should_fail (id int)"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("permission denied");
        }
    }

    private long insertCompany(String slug) {
        return jdbc.sql(
                        "INSERT INTO companies (slug, name, shop_type) VALUES (:slug, :slug, 'RETAIL_QUEUE') RETURNING id")
                .param("slug", slug)
                .query(Long.class)
                .single();
    }

    private void insertUser(String email, String role, Long companyId) {
        jdbc.sql("""
                        INSERT INTO users (company_id, email, full_name, role)
                        VALUES (:cid, :email, 'Test', :role)
                        """)
                .param("cid", companyId)
                .param("email", email)
                .param("role", role)
                .update();
    }
}
