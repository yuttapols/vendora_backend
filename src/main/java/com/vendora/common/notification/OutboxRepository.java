package com.vendora.common.notification;

import java.sql.Types;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class OutboxRepository {

    private final JdbcClient jdbc;

    OutboxRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void insert(Long companyId, String template, String recipient, String locale, String payload, Instant now) {
        jdbc.sql("""
                        INSERT INTO notification_outbox
                            (company_id, template, recipient, locale, payload, next_attempt_at, created_at)
                        VALUES (:companyId, :template, :recipient, :locale, CAST(:payload AS jsonb), :now, :now)
                        """)
                .param("companyId", companyId, Types.BIGINT)
                .param("template", template)
                .param("recipient", recipient)
                .param("locale", locale)
                .param("payload", payload)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .update();
    }

    // Leases one due message: other workers skip it until leaseUntil, so no row lock is held during SMTP.
    Optional<OutboxMessage> claimNext(Instant now, Instant leaseUntil) {
        return jdbc.sql("""
                        UPDATE notification_outbox SET next_attempt_at = :leaseUntil
                        WHERE id = (SELECT id FROM notification_outbox
                                    WHERE status IN ('PENDING','FAILED') AND next_attempt_at <= :now
                                    ORDER BY id LIMIT 1 FOR UPDATE SKIP LOCKED)
                        RETURNING id, template, recipient, locale, payload::text AS payload, attempts
                        """)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .param("leaseUntil", leaseUntil.atOffset(ZoneOffset.UTC))
                .query(OutboxMessage.class)
                .optional();
    }

    // The payload holds one-time links, so it is cleared once the mail is out.
    // Returns rows changed: 0 when the message is missing or not DEAD.
    int retryDead(long id, Instant now) {
        return jdbc.sql("""
                        UPDATE notification_outbox
                        SET status = 'PENDING', attempts = 0, next_attempt_at = :now, last_error = NULL
                        WHERE id = :id AND status = 'DEAD'
                        """)
                .param("id", id)
                .param("now", now.atOffset(java.time.ZoneOffset.UTC))
                .update();
    }

    boolean exists(long id) {
        return jdbc.sql("SELECT count(*) FROM notification_outbox WHERE id = :id")
                        .param("id", id)
                        .query(Long.class)
                        .single()
                > 0;
    }

    void markSent(long id, Instant now) {
        jdbc.sql("""
                        UPDATE notification_outbox
                        SET status = 'SENT', sent_at = :now, payload = '{}'::jsonb, last_error = NULL
                        WHERE id = :id
                        """).param("now", now.atOffset(ZoneOffset.UTC)).param("id", id).update();
    }

    void markFailed(long id, int attempts, boolean dead, Instant nextAttemptAt, String error) {
        jdbc.sql("""
                        UPDATE notification_outbox
                        SET status = :status, attempts = :attempts, next_attempt_at = :next, last_error = :error
                        WHERE id = :id
                        """)
                .param("status", dead ? "DEAD" : "FAILED")
                .param("attempts", attempts)
                .param("next", nextAttemptAt.atOffset(ZoneOffset.UTC))
                .param("error", error)
                .param("id", id)
                .update();
    }
}
