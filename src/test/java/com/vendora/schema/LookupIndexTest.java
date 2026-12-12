package com.vendora.schema;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.auth.repository.RefreshTokenRepository;
import com.vendora.common.retention.RetentionJob;
import com.vendora.common.security.ActionPurpose;
import com.vendora.common.security.ActionTokenService;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.tenant.ShopSlugResolver;
import com.vendora.common.tenant.TenantContext;
import com.vendora.company.repository.CompanyRepository;
import com.vendora.loyalty.repository.CustomerRepository;
import com.vendora.platform.service.ConsoleAuditQuery;
import com.vendora.staff.repository.UserRepository;
import com.vendora.support.AbstractIntegrationTest;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

// Runs the real lookups against 50 rows with sequential scans off and counts the index entries they read.
// Reading all of them means the index cannot find the row: usually the bound type does not match the column.
class LookupIndexTest extends AbstractIntegrationTest {

    @Autowired
    UserRepository users;

    @Autowired
    CustomerRepository customers;

    @Autowired
    CompanyRepository companies;

    @Autowired
    RefreshTokenRepository refreshTokens;

    @Autowired
    ActionTokenService actionTokens;

    @Autowired
    ShopSlugResolver slugs;

    @Autowired
    ConsoleAuditQuery audit;

    @Autowired
    RetentionJob retention;

    @Autowired
    TransactionTemplate tx;

    private long shop;

    @BeforeEach
    void fillTables() throws SQLException {
        jdbc.sql("""
                        INSERT INTO companies (slug, name, shop_type)
                        SELECT 'shop-' || g, 'S', 'RETAIL_QUEUE' FROM generate_series(1, 50) g
                        """).update();
        shop = jdbc.sql("SELECT min(id) FROM companies").query(Long.class).single();
        jdbc.sql("""
                        INSERT INTO users (company_id, email, full_name, role)
                        SELECT :shop, 'u' || g || '@x.test', 'U', 'EMPLOYEE' FROM generate_series(1, 50) g
                        """).param("shop", shop).update();
        jdbc.sql("""
                        INSERT INTO customers (company_id, email, password_hash, display_name)
                        SELECT :shop, 'c' || g || '@x.test', 'x', 'C' FROM generate_series(1, 50) g
                        """).param("shop", shop).update();
        jdbc.sql("""
                        INSERT INTO refresh_tokens (principal_type, principal_id, family_id, token_hash, expires_at)
                        SELECT 'STAFF', g, gen_random_uuid(), md5(g::text) || md5(g::text), now()
                        FROM generate_series(1, 50) g
                        """).update();
        jdbc.sql("""
                        INSERT INTO action_tokens (principal_type, principal_id, purpose, token_hash, expires_at)
                        SELECT 'STAFF', g, 'INVITE', md5(g::text) || md5(g::text), now()
                        FROM generate_series(1, 50) g
                        """).update();
        jdbc.sql("""
                        INSERT INTO audit_logs (actor_type, action, created_at)
                        SELECT 'SYSTEM', 'LOGIN_SUCCESS', now() - g * interval '1 minute' FROM generate_series(1, 200) g
                        """).update();
        // Only the owner may analyze; in production autovacuum does it.
        try (var owner = DriverManager.getConnection(
                        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var statement = owner.createStatement()) {
            statement.execute("ANALYZE");
        }
    }

    @Test
    void staffEmail_findsOneEntry() {
        assertReads("users", 1, () -> assertThat(users.findByEmail("U7@x.test")).isPresent());
        assertReads(
                "users", 1, () -> assertThat(users.existsByEmail("U7@x.test")).isTrue());
    }

    @Test
    void customerEmail_findsOneEntry() {
        TenantContext.runAs(shop, () -> {
            assertReads(
                    "customers",
                    1,
                    () -> assertThat(customers.findByEmail("C7@x.test")).isPresent());
            assertReads(
                    "customers",
                    1,
                    () -> assertThat(customers.existsByEmail("C7@x.test")).isTrue());
        });
    }

    @Test
    void slug_findsOneEntry() {
        assertReads(
                "companies", 1, () -> assertThat(slugs.companyIdOf("shop-7")).isPresent());
    }

    @Test
    void slugTaken_findsOneEntry() {
        assertReads(
                "companies",
                1,
                () -> assertThat(companies.existsBySlug("shop-7")).isTrue());
    }

    @Test
    void refreshTokenHash_findsOneEntry() {
        String hash =
                jdbc.sql("SELECT md5('7') || md5('7')").query(String.class).single();
        assertReads(
                "refresh_tokens",
                1,
                () -> assertThat(refreshTokens.findByTokenHash(hash)).isPresent());
        assertReads(
                "refresh_tokens",
                1,
                () -> assertThat(refreshTokens.findPrincipalId(hash, PrincipalType.STAFF))
                        .isPresent());
    }

    @Test
    void actionTokenHash_findsOneEntry() {
        String raw = actionTokens.create(PrincipalType.STAFF, 7, ActionPurpose.INVITE);
        assertReads("action_tokens", 1, () -> actionTokens.consume(raw, ActionPurpose.INVITE));
    }

    @Test
    void openActionTokensOfAccount_findsOneEntry() {
        assertReads("action_tokens", 1, () -> actionTokens.create(PrincipalType.STAFF, 7, ActionPurpose.INVITE));
    }

    @Test
    void auditOfAllShops_readsOnePage() {
        assertReads("audit_logs", 51, () -> audit.list(null, null, null, null, null));
    }

    // Every deleted token is checked against replaced_by_id; without an index that is one table scan per row.
    @Test
    void retentionOfRefreshTokens_doesNotScanTheTablePerRow() {
        clock.advance(Duration.ofDays(60));
        tx.executeWithoutResult(status -> {
            jdbc.sql("SET LOCAL enable_seqscan = off").update();
            long before = sequentialScans("refresh_tokens");
            retention.run();
            assertThat(sequentialScans("refresh_tokens") - before).isZero();
        });
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens")
                        .query(Long.class)
                        .single())
                .isZero();
    }

    private void assertReads(String table, long expected, Runnable lookup) {
        tx.executeWithoutResult(status -> {
            jdbc.sql("SET LOCAL enable_seqscan = off").update();
            long entries = indexEntriesRead(table);
            long seqScans = sequentialScans(table);
            lookup.run();
            assertThat(sequentialScans(table) - seqScans)
                    .as("sequential scans of %s", table)
                    .isZero();
            assertThat(indexEntriesRead(table) - entries)
                    .as("index entries read in %s", table)
                    .isEqualTo(expected);
        });
    }

    // The counters belong to the connection and may still hold earlier work, so callers compare two readings.
    private long indexEntriesRead(String table) {
        return jdbc.sql("""
                        SELECT sum(pg_stat_get_xact_tuples_returned(indexrelid)) FROM pg_index
                        WHERE indrelid = CAST(:table AS regclass)
                        """).param("table", table).query(Long.class).single();
    }

    private long sequentialScans(String table) {
        return jdbc.sql("SELECT pg_stat_get_xact_numscans(CAST(:table AS regclass))")
                .param("table", table)
                .query(Long.class)
                .single();
    }
}
