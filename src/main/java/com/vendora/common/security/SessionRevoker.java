package com.vendora.common.security;

import java.time.Clock;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// BR-U4: old access tokens stop working at once and every refresh token is revoked.
@Component
public class SessionRevoker {

    private final JdbcClient jdbc;
    private final TokenVersionCache tokenVersions;
    private final SessionLock lock;
    private final Clock clock;

    public SessionRevoker(JdbcClient jdbc, TokenVersionCache tokenVersions, SessionLock lock, Clock clock) {
        this.jdbc = jdbc;
        this.tokenVersions = tokenVersions;
        this.lock = lock;
        this.clock = clock;
    }

    // Returns the new token version.
    @Transactional(propagation = Propagation.MANDATORY)
    public int revokeAll(PrincipalType type, long principalId) {
        lock.acquire(type, principalId);
        // Expired tokens are useless already, and the retention job may be locking them in another order.
        jdbc.sql("""
                        UPDATE refresh_tokens SET revoked_at = :now
                        WHERE principal_type = :type AND principal_id = :id
                          AND revoked_at IS NULL AND expires_at > :now
                        """)
                .param("now", clock.instant().atOffset(ZoneOffset.UTC))
                .param("type", type.name())
                .param("id", principalId)
                .update();
        return tokenVersions.bump(type, principalId);
    }
}
