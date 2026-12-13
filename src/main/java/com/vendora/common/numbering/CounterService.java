package com.vendora.common.numbering;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Gap-free numbers per shop and period (doc 05 §10). The counter row stays locked until the caller commits, so
// concurrent callers queue up, and a rollback gives the number back. Call it as late as possible.
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class CounterService {

    public enum Scope {
        QUEUE,
        RECEIPT
    }

    private final JdbcClient jdbc;

    public CounterService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public int next(long companyId, Scope scope, String periodKey) {
        return jdbc.sql("""
                        INSERT INTO counters (company_id, scope, period_key, last_value)
                        VALUES (:cid, :scope, :period, 1)
                        ON CONFLICT (company_id, scope, period_key)
                        DO UPDATE SET last_value = counters.last_value + 1
                        RETURNING last_value
                        """)
                .param("cid", companyId)
                .param("scope", scope.name())
                .param("period", periodKey)
                .query(Integer.class)
                .single();
    }
}
