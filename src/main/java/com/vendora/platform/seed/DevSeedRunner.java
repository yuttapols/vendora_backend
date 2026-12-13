package com.vendora.platform.seed;

import com.vendora.common.security.TokenHasher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

// Demo shops and accounts for dev/sit. A shop whose slug exists is skipped, so reruns are safe.
@Component
@Profile({"dev", "sit"})
@Order(20)
public class DevSeedRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevSeedRunner.class);

    private static final int TABLES = 6;

    private record Shop(
            String slug,
            String name,
            String shopType,
            String theme,
            String promptpayId,
            String bankAccountNo,
            String ownerEmail,
            String staffEmail) {}

    private static final Shop COFFEE = new Shop(
            "vendora-coffee",
            "Vendora Coffee",
            "RETAIL_QUEUE",
            "vendora",
            "0812345678",
            null,
            "owner.coffee@vendora.local",
            "staff.coffee@vendora.local");

    private static final Shop SOMTAM = new Shop(
            "baan-somtam",
            "บ้านส้มตำ",
            "DINE_IN_TABLE",
            "sunset",
            null,
            "1234567890",
            "owner.somtam@vendora.local",
            "staff.somtam@vendora.local");

    private final JdbcClient jdbc;
    private final PasswordEncoder encoder;
    private final TransactionTemplate tx;
    private final String password;

    public DevSeedRunner(
            JdbcClient jdbc,
            PasswordEncoder encoder,
            TransactionTemplate tx,
            @Value("${vendora.seed.default-password:}") String password) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.tx = tx;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (password == null || password.isBlank()) {
            log.warn("Dev seed skipped: SEED_DEFAULT_PASSWORD is not set");
            return;
        }
        String hash = encoder.encode(password);
        tx.executeWithoutResult(status -> {
            if (SeedUsers.insert(jdbc, null, "super@vendora.local", hash, "Vendora Super Admin", "SUPER_ADMIN")) {
                log.info("Dev seed: created super@vendora.local");
            }
            seedShop(COFFEE, hash);
            seedShop(SOMTAM, hash);
            seedCatalog(COFFEE.slug(), CatalogSeed.COFFEE);
            seedCatalog(SOMTAM.slug(), CatalogSeed.SOMTAM);
            seedTables(SOMTAM.slug());
        });
    }

    // Only for a shop that never had a table.
    private void seedTables(String slug) {
        Long companyId =
                jdbc.sql("""
                        SELECT c.id FROM companies c
                        WHERE c.slug = :slug AND NOT EXISTS (SELECT 1 FROM dining_tables t WHERE t.company_id = c.id)
                        """).param("slug", slug).query(Long.class).optional().orElse(null);
        if (companyId == null) {
            return;
        }
        for (int n = 1; n <= TABLES; n++) {
            jdbc.sql("""
                            INSERT INTO dining_tables (company_id, name, seats, qr_token, sort_order)
                            VALUES (:cid, :name, 4, :token, :ord)
                            """)
                    .param("cid", companyId)
                    .param("name", "โต๊ะ " + n)
                    .param("token", TokenHasher.newOpaqueToken())
                    .param("ord", n)
                    .update();
        }
        log.info("Dev seed: created {} tables of {}", TABLES, slug);
    }

    private void seedCatalog(String slug, java.util.List<CatalogSeed.Section> sections) {
        jdbc.sql("SELECT id FROM companies WHERE slug = :slug")
                .param("slug", slug)
                .query(Long.class)
                .optional()
                .filter(companyId -> CatalogSeed.insertIfEmpty(jdbc, companyId, sections))
                .ifPresent(companyId -> log.info("Dev seed: created catalog of {}", slug));
    }

    private void seedShop(Shop shop, String hash) {
        Long companyId = jdbc.sql("""
                        INSERT INTO companies (slug, name, shop_type, status, is_published, onboarding_completed_at,
                                               theme_preset)
                        VALUES (:slug, :name, :type, 'ACTIVE', TRUE, now(), :theme)
                        ON CONFLICT (slug) DO NOTHING
                        RETURNING id
                        """)
                .param("slug", shop.slug())
                .param("name", shop.name())
                .param("type", shop.shopType())
                .param("theme", shop.theme())
                .query(Long.class)
                .optional()
                .orElse(null);
        if (companyId == null) {
            return;
        }
        jdbc.sql("""
                        INSERT INTO company_payment_settings (company_id, cash_enabled,
                            promptpay_enabled, promptpay_id, promptpay_account_name,
                            bank_transfer_enabled, bank_code, bank_name, bank_account_name, bank_account_no)
                        VALUES (:cid, TRUE, :pp, :ppId, :ppName, :bank, :bankCode, :bankName, :bankAccName, :bankNo)
                        """)
                .param("cid", companyId)
                .param("pp", shop.promptpayId() != null)
                .param("ppId", shop.promptpayId())
                .param("ppName", shop.promptpayId() == null ? null : shop.name())
                .param("bank", shop.bankAccountNo() != null)
                .param("bankCode", shop.bankAccountNo() == null ? null : "KBANK")
                .param("bankName", shop.bankAccountNo() == null ? null : "Kasikornbank")
                .param("bankAccName", shop.bankAccountNo() == null ? null : shop.name())
                .param("bankNo", shop.bankAccountNo())
                .update();
        jdbc.sql("""
                        INSERT INTO business_hours (company_id, day_of_week, open_time, close_time)
                        SELECT :cid, d, TIME '09:00', TIME '21:00' FROM generate_series(1, 7) AS d
                        """).param("cid", companyId).update();
        SeedUsers.insert(jdbc, companyId, shop.ownerEmail(), hash, "Owner " + shop.name(), "ADMIN_COMPANY");
        SeedUsers.insert(jdbc, companyId, shop.staffEmail(), hash, "Staff " + shop.name(), "EMPLOYEE");
        log.info("Dev seed: created shop {}", shop.slug());
    }
}
