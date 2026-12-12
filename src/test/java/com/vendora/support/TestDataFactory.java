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

    // Same rows a real signup creates.
    public static void shopDefaults(JdbcClient jdbc, long companyId) {
        jdbc.sql("INSERT INTO company_payment_settings (company_id) VALUES (:cid)")
                .param("cid", companyId)
                .update();
        jdbc.sql("""
                        INSERT INTO business_hours (company_id, day_of_week, open_time, close_time)
                        SELECT :cid, d, TIME '10:00', TIME '20:00' FROM generate_series(1, 7) AS d
                        """).param("cid", companyId).update();
    }

    public static long staff(JdbcClient jdbc, long companyId, String email, String role) {
        return jdbc.sql("""
                        INSERT INTO users (company_id, email, password_hash, full_name, role, status, email_verified_at)
                        VALUES (:cid, :email, '{noop}x', 'Staff', :role, 'ACTIVE', now()) RETURNING id
                        """)
                .param("cid", companyId)
                .param("email", email)
                .param("role", role)
                .query(Long.class)
                .single();
    }

    public static long superAdmin(JdbcClient jdbc, String email) {
        return jdbc.sql("""
                        INSERT INTO users (email, password_hash, full_name, role, status, email_verified_at)
                        VALUES (:email, '{noop}x', 'Root', 'SUPER_ADMIN', 'ACTIVE', now()) RETURNING id
                        """).param("email", email).query(Long.class).single();
    }

    public static long customer(JdbcClient jdbc, long companyId, String phone) {
        return jdbc.sql("""
                        INSERT INTO customers (company_id, phone, password_hash, display_name)
                        VALUES (:cid, :phone, '{noop}x', 'Member') RETURNING id
                        """)
                .param("cid", companyId)
                .param("phone", phone)
                .query(Long.class)
                .single();
    }

    public static void password(JdbcClient jdbc, long userId, String hash) {
        jdbc.sql("UPDATE users SET password_hash = :hash WHERE id = :id")
                .param("hash", hash)
                .param("id", userId)
                .update();
    }
}
