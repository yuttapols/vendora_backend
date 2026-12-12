package com.vendora.platform.seed;

import org.springframework.jdbc.core.simple.JdbcClient;

final class SeedUsers {

    private SeedUsers() {}

    // ACTIVE and verified; an existing email is left as it is.
    static boolean insert(JdbcClient jdbc, Long companyId, String email, String hash, String fullName, String role) {
        return jdbc.sql("""
                        INSERT INTO users (company_id, email, password_hash, full_name, role, status, email_verified_at)
                        VALUES (:cid, :email, :hash, :name, :role, 'ACTIVE', now())
                        ON CONFLICT (email) DO NOTHING
                        """)
                        .param("cid", companyId)
                        .param("email", email)
                        .param("hash", hash)
                        .param("name", fullName)
                        .param("role", role)
                        .update()
                > 0;
    }
}
