package com.vendora.ordering.repository;

import com.vendora.ordering.dto.TableDto.OpenBillDto;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// Every query is scoped by company.
@Repository
public class TableQueries {

    private static final String OPEN_BILLS = """
            SELECT b.table_id, b.id, b.total_satang, b.opened_at, b.bill_requested_at, b.payment_status,
                   (SELECT count(*) FROM orders o
                    WHERE o.company_id = b.company_id AND o.bill_id = b.id AND o.status <> 'CANCELLED') AS order_count
            FROM bills b
            WHERE b.company_id = :cid AND b.status = 'OPEN' AND b.bill_type = 'TABLE'
            """;

    private final JdbcClient jdbc;

    public TableQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // By table id.
    public Map<Long, OpenBillDto> openBills(long companyId) {
        Map<Long, OpenBillDto> bills = new HashMap<>();
        jdbc.sql(OPEN_BILLS).param("cid", companyId).query(rs -> {
            bills.put(rs.getLong("table_id"), toBill(rs));
        });
        return bills;
    }

    public OpenBillDto openBill(long companyId, long tableId) {
        return jdbc.sql(OPEN_BILLS + " AND b.table_id = :tid")
                .param("cid", companyId)
                .param("tid", tableId)
                .query((rs, i) -> toBill(rs))
                .optional()
                .orElse(null);
    }

    // Held until the transaction ends, so two requests cannot both take the last free place.
    public void lockTableLimit(long companyId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('vendora.table_limit:' || :cid, 0))")
                .param("cid", companyId)
                .query(rs -> {});
    }

    public int lastSortOrder(long companyId) {
        return jdbc.sql("""
                        SELECT coalesce(max(sort_order), 0) FROM dining_tables
                        WHERE company_id = :cid AND deleted_at IS NULL
                        """).param("cid", companyId).query(Integer.class).single();
    }

    private static OpenBillDto toBill(ResultSet rs) throws SQLException {
        return new OpenBillDto(
                rs.getLong("id"),
                rs.getLong("total_satang"),
                rs.getLong("order_count"),
                instant(rs, "opened_at"),
                instant(rs, "bill_requested_at"),
                rs.getString("payment_status"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
