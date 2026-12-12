package com.vendora.common.security;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Issuing, rotating and revoking refresh tokens of one account take turns; held until the transaction ends.
// Without it, a token created while the others are being revoked would survive.
// Locks the account row itself, because login and password change update that row in the same transaction.
@Component
public class SessionLock {

    private final JdbcClient jdbc;

    public SessionLock(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void acquire(PrincipalType type, long principalId) {
        String sql = switch (type) {
            case STAFF -> "SELECT 1 FROM users WHERE id = :id FOR NO KEY UPDATE";
            case CUSTOMER -> "SELECT 1 FROM customers WHERE id = :id FOR NO KEY UPDATE";
        };
        jdbc.sql(sql).param("id", principalId).query(Integer.class).optional();
    }
}
