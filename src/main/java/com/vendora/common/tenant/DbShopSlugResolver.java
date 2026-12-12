package com.vendora.common.tenant;

import java.util.Locale;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

// Direct DB lookup; VDR-113 replaces it with a Redis-cached resolver.
@Component
public class DbShopSlugResolver implements ShopSlugResolver {

    private final JdbcClient jdbc;

    public DbShopSlugResolver(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Long> companyIdOf(String slug) {
        return jdbc.sql("SELECT id FROM companies WHERE slug = :slug")
                .param("slug", slug.toLowerCase(Locale.ROOT))
                .query(Long.class)
                .optional();
    }
}
