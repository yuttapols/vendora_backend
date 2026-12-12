package com.vendora.auth.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.security.TokenHasher;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// One-time links for email verification, invites and password resets. Only hashes are stored.
@Service
public class ActionTokenService {

    public record ActionTokenClaim(PrincipalType type, long principalId) {}

    private final JdbcClient jdbc;
    private final Clock clock;

    public ActionTokenService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    // A new token cancels older unused ones of the same purpose.
    @Transactional
    public String create(PrincipalType type, long principalId, ActionPurpose purpose) {
        Instant now = clock.instant();
        jdbc.sql("""
                        UPDATE action_tokens SET used_at = :now
                        WHERE principal_type = :type AND principal_id = :id AND purpose = :purpose AND used_at IS NULL
                        """)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .param("type", type.name())
                .param("id", principalId)
                .param("purpose", purpose.name())
                .update();
        String raw = TokenHasher.newOpaqueToken();
        jdbc.sql("""
                        INSERT INTO action_tokens
                            (principal_type, principal_id, purpose, token_hash, expires_at, created_at)
                        VALUES (:type, :id, :purpose, :hash, :expires, :now)
                        """)
                .param("type", type.name())
                .param("id", principalId)
                .param("purpose", purpose.name())
                .param("hash", TokenHasher.sha256Hex(raw))
                .param("expires", now.plus(purpose.ttl()).atOffset(ZoneOffset.UTC))
                .param("now", now.atOffset(ZoneOffset.UTC))
                .update();
        return raw;
    }

    // Single UPDATE, so two parallel requests cannot both use the token.
    // Joins the caller's transaction: if the action fails afterwards the token stays usable.
    @Transactional
    public ActionTokenClaim consume(String raw, ActionPurpose expected) {
        return jdbc.sql("""
                        UPDATE action_tokens SET used_at = :now
                        WHERE token_hash = :hash AND purpose = :purpose AND used_at IS NULL AND expires_at > :now
                        RETURNING principal_type, principal_id
                        """)
                .param("now", clock.instant().atOffset(ZoneOffset.UTC))
                .param("hash", TokenHasher.sha256Hex(raw))
                .param("purpose", expected.name())
                .query((rs, n) -> new ActionTokenClaim(
                        PrincipalType.valueOf(rs.getString("principal_type")), rs.getLong("principal_id")))
                .optional()
                .orElseThrow(() -> new BusinessException(ErrorCode.ACTION_TOKEN_INVALID));
    }
}
