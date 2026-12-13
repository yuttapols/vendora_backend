package com.vendora.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.platform.seed.BootstrapSuperAdminRunner;
import com.vendora.platform.seed.DevSeedRunner;
import com.vendora.support.AbstractIntegrationTest;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

class SeedTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "Seed-Pass-2026";

    @Autowired
    PasswordEncoder encoder;

    @Autowired
    TransactionTemplate tx;

    private DevSeedRunner seed(String password) {
        return new DevSeedRunner(jdbc, encoder, tx, password);
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    @Test
    void seed_createsTwoShopsAndFiveAccounts() throws Exception {
        seed(PASSWORD).run(null);

        assertThat(count("SELECT count(*) FROM companies WHERE status = 'ACTIVE' AND is_published"))
                .isEqualTo(2);
        assertThat(count("SELECT count(*) FROM users WHERE status = 'ACTIVE' AND email_verified_at IS NOT NULL"))
                .isEqualTo(5);
        assertThat(count("SELECT count(*) FROM users WHERE role = 'SUPER_ADMIN' AND email = 'super@vendora.local'"))
                .isEqualTo(1);

        Map<String, Object> coffee = jdbc.sql("""
                        SELECT c.shop_type, c.theme_preset, p.promptpay_enabled, p.promptpay_id, p.cash_enabled,
                               (SELECT count(*) FROM business_hours b WHERE b.company_id = c.id) AS hours
                        FROM companies c JOIN company_payment_settings p ON p.company_id = c.id
                        WHERE c.slug = 'vendora-coffee'
                        """).query().singleRow();
        assertThat(coffee)
                .containsEntry("shop_type", "RETAIL_QUEUE")
                .containsEntry("theme_preset", "vendora")
                .containsEntry("promptpay_enabled", true)
                .containsEntry("promptpay_id", "0812345678")
                .containsEntry("cash_enabled", true)
                .containsEntry("hours", 7L);

        Map<String, Object> somtam = jdbc.sql("""
                        SELECT c.shop_type, c.theme_preset, p.bank_transfer_enabled, p.bank_account_no
                        FROM companies c JOIN company_payment_settings p ON p.company_id = c.id
                        WHERE c.slug = 'baan-somtam'
                        """).query().singleRow();
        assertThat(somtam)
                .containsEntry("shop_type", "DINE_IN_TABLE")
                .containsEntry("theme_preset", "sunset")
                .containsEntry("bank_transfer_enabled", true)
                .containsEntry("bank_account_no", "1234567890");

        assertThat(jdbc.sql("""
                        SELECT u.role FROM users u JOIN companies c ON c.id = u.company_id
                        WHERE c.slug = 'baan-somtam' ORDER BY u.role
                        """).query(String.class).list()).containsExactly("ADMIN_COMPANY", "EMPLOYEE");
    }

    @Test
    void seed_isIdempotent() throws Exception {
        seed(PASSWORD).run(null);
        seed(PASSWORD).run(null);

        assertThat(count("SELECT count(*) FROM companies")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM users")).isEqualTo(5);
    }

    // doc 06 §4.4: coffee 3 categories 12 products, somtam 4 categories 16 products.
    @Test
    void seed_createsCatalogOfBothShops_once() throws Exception {
        seed(PASSWORD).run(null);
        seed(PASSWORD).run(null);

        assertThat(catalogCount("categories", "vendora-coffee")).isEqualTo(3);
        assertThat(catalogCount("products", "vendora-coffee")).isEqualTo(12);
        assertThat(catalogCount("categories", "baan-somtam")).isEqualTo(4);
        assertThat(catalogCount("products", "baan-somtam")).isEqualTo(16);
        assertThat(count("SELECT count(*) FROM products WHERE track_stock")).isPositive();
        // Coffee drinks: sweetness, size and +shot (8 drinks x 3 groups).
        assertThat(catalogCount("option_groups", "vendora-coffee")).isEqualTo(24);
        assertThat(count("SELECT count(*) FROM option_groups g WHERE NOT EXISTS"
                        + " (SELECT 1 FROM options o WHERE o.option_group_id = g.id)"))
                .isZero();
        assertThat(count("SELECT count(*) FROM stock_movements"))
                .isEqualTo(count("SELECT count(*) FROM products WHERE stock_qty > 0"));
    }

    // Shops seeded before the catalog existed get it on the next start.
    @Test
    void seed_addsCatalogToExistingShopWithoutCategories() throws Exception {
        seed(PASSWORD).run(null);
        jdbc.sql("DELETE FROM stock_movements").update();
        jdbc.sql("DELETE FROM products").update();
        jdbc.sql("DELETE FROM categories").update();
        seed(PASSWORD).run(null);
        assertThat(catalogCount("products", "vendora-coffee")).isEqualTo(12);
    }

    private long catalogCount(String table, String slug) {
        return jdbc.sql("SELECT count(*) FROM " + table
                        + " t JOIN companies c ON c.id = t.company_id WHERE c.slug = :slug")
                .param("slug", slug)
                .query(Long.class)
                .single();
    }

    @Test
    void seed_withoutPasswordEnv_skips() throws Exception {
        seed("").run(null);
        seed(null).run(null);

        assertThat(count("SELECT count(*) FROM companies")).isZero();
        assertThat(count("SELECT count(*) FROM users")).isZero();
    }

    @Test
    void seedAccounts_canLogin() throws Exception {
        seed(PASSWORD).run(null);

        for (String email : new String[] {
            "super@vendora.local",
            "owner.coffee@vendora.local",
            "staff.coffee@vendora.local",
            "owner.somtam@vendora.local",
            "staff.somtam@vendora.local"
        }) {
            http.post()
                    .uri("/api/v1/auth/login")
                    .header("X-Client", "native")
                    .body(Map.of("email", email, "password", PASSWORD))
                    .exchange()
                    .expectStatus()
                    .isOk();
        }
        http.get()
                .uri("/api/v1/public/shops/vendora-coffee")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.data.theme.preset")
                .isEqualTo("vendora");
    }

    @Test
    void bootstrap_createsOnlyWhenNoSuperAdmin() throws Exception {
        new BootstrapSuperAdminRunner(jdbc, encoder, "", "").run(null);
        assertThat(count("SELECT count(*) FROM users")).isZero();

        new BootstrapSuperAdminRunner(jdbc, encoder, " Root@Vendora.test ", PASSWORD).run(null);
        new BootstrapSuperAdminRunner(jdbc, encoder, "second@vendora.test", PASSWORD).run(null);

        assertThat(jdbc.sql("""
                        SELECT email::text FROM users
                        WHERE role = 'SUPER_ADMIN' AND status = 'ACTIVE' AND email_verified_at IS NOT NULL
                        """).query(String.class).list()).containsExactly("root@vendora.test");
        http.post()
                .uri("/api/v1/auth/login")
                .header("X-Client", "native")
                .body(Map.of("email", "root@vendora.test", "password", PASSWORD))
                .exchange()
                .expectStatus()
                .isOk();
    }
}
