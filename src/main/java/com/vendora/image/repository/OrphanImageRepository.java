package com.vendora.image.repository;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OrphanImageRepository {

    public record Orphan(long id, String publicId, String type, int attempts) {}

    private final JdbcClient jdbc;

    public OrphanImageRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Orphan insert(long companyId, String publicId, String type, Instant nextAttemptAt) {
        return jdbc.sql("""
                        INSERT INTO orphan_images (company_id, public_id, type, next_attempt_at)
                        VALUES (:cid, :publicId, :type, :next)
                        RETURNING id, public_id, type, attempts
                        """)
                .param("cid", companyId)
                .param("publicId", publicId)
                .param("type", type)
                .param("next", nextAttemptAt.atOffset(ZoneOffset.UTC))
                .query(Orphan.class)
                .single();
    }

    // The lease keeps another run away while the delete call is in flight.
    public List<Orphan> claimDue(Instant now, Duration lease, int limit) {
        return jdbc.sql("""
                        UPDATE orphan_images SET next_attempt_at = :leaseEnd
                        WHERE id IN (SELECT id FROM orphan_images WHERE next_attempt_at <= :now
                                     ORDER BY next_attempt_at LIMIT :limit FOR UPDATE SKIP LOCKED)
                        RETURNING id, public_id, type, attempts
                        """)
                .param("leaseEnd", now.plus(lease).atOffset(ZoneOffset.UTC))
                .param("now", now.atOffset(ZoneOffset.UTC))
                .param("limit", limit)
                .query(Orphan.class)
                .list();
    }

    public void delete(long id) {
        jdbc.sql("DELETE FROM orphan_images WHERE id = :id").param("id", id).update();
    }

    public void markFailed(long id, String error, Instant nextAttemptAt) {
        jdbc.sql("""
                        UPDATE orphan_images
                        SET attempts = attempts + 1, last_error = left(:error, 300), next_attempt_at = :next
                        WHERE id = :id
                        """)
                .param("error", error)
                .param("next", nextAttemptAt.atOffset(ZoneOffset.UTC))
                .param("id", id)
                .update();
    }
}
