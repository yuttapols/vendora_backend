package com.vendora.support;

import org.springframework.jdbc.core.simple.JdbcClient;

// Inserts rows directly with SQL so tests do not depend on the service under test.
public final class TestDataFactory {

    private TestDataFactory() {}

    public static long company(JdbcClient jdbc, String slug, String shopType) {
        return jdbc.sql("""
                        INSERT INTO companies (slug, name, shop_type, status, is_published)
                        VALUES (:slug, :name, :type, 'ACTIVE', TRUE) RETURNING id
                        """)
                .param("slug", slug)
                .param("name", "Shop " + slug)
                .param("type", shopType)
                .query(Long.class)
                .single();
    }
}
