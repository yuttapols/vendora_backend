package com.vendora.payment.repository;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentQueries {

    private final JdbcClient jdbc;

    public PaymentQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // Two requests with the same key take turns; the second one finds the payment of the first.
    public void lockIdempotencyKey(long companyId, UUID key) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('vendora.payment:' || :cid || ':' || :key, 0))")
                .param("cid", companyId)
                .param("key", key.toString())
                .query(rs -> {});
    }
}
