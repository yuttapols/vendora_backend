package com.vendora.common.retention;

import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// Each call deletes one batch in its own short transaction and returns the rows deleted.
@Repository
class RetentionRepository {

    private final JdbcClient jdbc;

    RetentionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // Lowest id first and no SKIP LOCKED: a token must go before, or together with, the one replacing it.
    int deleteRefreshTokens(Instant cutoff, int limit) {
        return delete("""
                        DELETE FROM refresh_tokens
                        WHERE id IN (SELECT id FROM refresh_tokens
                                     WHERE expires_at < :cutoff OR revoked_at < :cutoff
                                     ORDER BY id LIMIT :limit FOR UPDATE)
                        """, cutoff, limit);
    }

    int deleteActionTokens(Instant cutoff, int limit) {
        return delete("""
                        DELETE FROM action_tokens
                        WHERE id IN (SELECT id FROM action_tokens
                                     WHERE expires_at < :cutoff
                                     ORDER BY id LIMIT :limit FOR UPDATE)
                        """, cutoff, limit);
    }

    int deleteSentMails(Instant cutoff, int limit) {
        return delete("""
                        DELETE FROM notification_outbox
                        WHERE id IN (SELECT id FROM notification_outbox
                                     WHERE status = 'SENT' AND sent_at < :cutoff
                                     ORDER BY id LIMIT :limit FOR UPDATE)
                        """, cutoff, limit);
    }

    private int delete(String sql, Instant cutoff, int limit) {
        return jdbc.sql(sql)
                .param("cutoff", cutoff.atOffset(ZoneOffset.UTC))
                .param("limit", limit)
                .update();
    }
}
