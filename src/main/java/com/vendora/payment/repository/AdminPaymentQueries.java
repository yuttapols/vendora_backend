package com.vendora.payment.repository;

import com.vendora.common.response.TimeCursor;
import com.vendora.common.search.HistoryQuery;
import com.vendora.payment.dto.AdminPaymentRow;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// Payment rows of the back office in one query each, with the queue number, table, guest and staff names joined
// (design ITER4 §3.4, no N+1). company_id is in every statement: @TenantId does not apply here. guestPhone comes
// back in full; the service masks it for employees.
@Repository
public class AdminPaymentQueries {

    public record Filter(
            Collection<String> statuses,
            Collection<String> methods,
            Instant from,
            Instant to,
            HistoryQuery.Search search,
            boolean oldestFirst) {}

    // Queue number from the first order of the bill; name and phone from the latest order that has one (a table
    // bill has many rounds, the newest guest details are the best guess).
    private static final String SELECT = """
            SELECT p.id, p.version, p.bill_id, b.bill_type, p.method, p.amount_satang, p.status,
                   (p.slip_image_id IS NOT NULL) AS has_slip, p.cash_received_satang, p.change_satang,
                   p.created_by_type, p.created_at, p.confirmed_at, cu.full_name AS confirmed_by_name,
                   p.rejected_at, ru.full_name AS rejected_by_name, p.reject_reason,
                   p.voided_at, vu.full_name AS voided_by_name, p.void_reason, p.business_date,
                   fo.queue_no, t.name AS table_name, g.guest_name, g.guest_phone
              FROM payments p
              JOIN bills b ON b.company_id = p.company_id AND b.id = p.bill_id
              LEFT JOIN dining_tables t ON t.company_id = b.company_id AND t.id = b.table_id
              LEFT JOIN users cu ON cu.company_id = p.company_id AND cu.id = p.confirmed_by_user_id
              LEFT JOIN users ru ON ru.company_id = p.company_id AND ru.id = p.rejected_by_user_id
              LEFT JOIN users vu ON vu.company_id = p.company_id AND vu.id = p.voided_by_user_id
              LEFT JOIN LATERAL (
                    SELECT o.queue_no FROM orders o
                     WHERE o.company_id = p.company_id AND o.bill_id = p.bill_id
                     ORDER BY o.placed_at, o.id LIMIT 1) fo ON TRUE
              LEFT JOIN LATERAL (
                    SELECT o.guest_name, o.guest_phone FROM orders o
                     WHERE o.company_id = p.company_id AND o.bill_id = p.bill_id
                       AND (o.guest_name IS NOT NULL OR o.guest_phone IS NOT NULL)
                     ORDER BY o.placed_at DESC, o.id DESC LIMIT 1) g ON TRUE
             WHERE p.company_id = :cid
            """;

    private final JdbcClient jdbc;

    public AdminPaymentQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // Asks for one row more than size so the caller knows whether a next page exists. oldestFirst is the queue of
    // PENDING payments (idx_payments_pending); otherwise newest first (idx_payments_history).
    public List<AdminPaymentRow> page(long cid, Filter filter, TimeCursor after, int size) {
        StringBuilder sql = new StringBuilder(SELECT);
        Map<String, Object> params = new HashMap<>();
        params.put("cid", cid);
        if (!filter.statuses().isEmpty()) {
            sql.append(" AND p.status IN (:statuses)");
            params.put("statuses", filter.statuses());
        }
        if (!filter.methods().isEmpty()) {
            sql.append(" AND p.method IN (:methods)");
            params.put("methods", filter.methods());
        }
        if (filter.from() != null) {
            sql.append(" AND p.created_at >= :from");
            params.put("from", filter.from().atOffset(ZoneOffset.UTC));
        }
        if (filter.to() != null) {
            sql.append(" AND p.created_at < :to");
            params.put("to", filter.to().atOffset(ZoneOffset.UTC));
        }
        if (filter.search() != null) {
            sql.append("""
                     AND EXISTS (SELECT 1 FROM orders so
                                  LEFT JOIN dining_tables st ON st.company_id = so.company_id AND st.id = so.table_id
                                 WHERE so.company_id = :cid AND so.bill_id = p.bill_id AND """)
                    .append(filter.search()
                            .condition("so.queue_no", "so.guest_phone", "so.guest_name", "st.name", params))
                    .append(")");
        }
        String direction = filter.oldestFirst() ? "ASC" : "DESC";
        if (after != null) {
            sql.append(" AND (p.created_at, p.id) ")
                    .append(filter.oldestFirst() ? ">" : "<")
                    .append(" (:cursorAt, :cursorId)");
            params.put("cursorAt", after.at().atOffset(ZoneOffset.UTC));
            params.put("cursorId", after.id());
        }
        sql.append(" ORDER BY p.created_at ")
                .append(direction)
                .append(", p.id ")
                .append(direction);
        sql.append(" LIMIT :limit");
        params.put("limit", size + 1);
        return jdbc.sql(sql.toString())
                .params(params)
                .query(AdminPaymentQueries::row)
                .list();
    }

    public Optional<AdminPaymentRow> find(long cid, long paymentId) {
        return jdbc.sql(SELECT + " AND p.id = :id")
                .param("cid", cid)
                .param("id", paymentId)
                .query(AdminPaymentQueries::row)
                .optional();
    }

    // Newest first (idx_payments_bill).
    public List<AdminPaymentRow> ofBill(long cid, long billId) {
        return jdbc.sql(SELECT + " AND p.bill_id = :billId ORDER BY p.id DESC")
                .param("cid", cid)
                .param("billId", billId)
                .query(AdminPaymentQueries::row)
                .list();
    }

    // The name of a staff of this shop, for who gave the special discount of a bill (design ITER6 §10.3).
    public Optional<String> staffName(long cid, long userId) {
        return jdbc.sql("SELECT full_name FROM users WHERE company_id = :cid AND id = :id")
                .param("cid", cid)
                .param("id", userId)
                .query(String.class)
                .optional();
    }

    // Outside a transaction on purpose: the download that follows must not hold a connection. Empty when the
    // payment is not of this shop or has no slip. The id never leaves the server.
    public Optional<Long> slipImageId(long cid, long paymentId) {
        return jdbc
                .sql("SELECT slip_image_id FROM payments WHERE company_id = :cid AND id = :id")
                .param("cid", cid)
                .param("id", paymentId)
                .query((rs, n) -> rs.getObject("slip_image_id", Long.class))
                .list()
                .stream()
                .filter(Objects::nonNull)
                .findFirst();
    }

    private static AdminPaymentRow row(ResultSet rs, int n) throws SQLException {
        return new AdminPaymentRow(
                rs.getLong("id"),
                rs.getInt("version"),
                rs.getLong("bill_id"),
                rs.getString("bill_type"),
                rs.getString("queue_no"),
                rs.getString("table_name"),
                rs.getString("guest_name"),
                rs.getString("guest_phone"),
                rs.getString("method"),
                rs.getLong("amount_satang"),
                rs.getString("status"),
                rs.getBoolean("has_slip"),
                rs.getObject("cash_received_satang", Long.class),
                rs.getObject("change_satang", Long.class),
                rs.getString("created_by_type"),
                instant(rs, "created_at"),
                instant(rs, "confirmed_at"),
                rs.getString("confirmed_by_name"),
                instant(rs, "rejected_at"),
                rs.getString("rejected_by_name"),
                rs.getString("reject_reason"),
                instant(rs, "voided_at"),
                rs.getString("voided_by_name"),
                rs.getString("void_reason"),
                rs.getObject("business_date", LocalDate.class));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime at = rs.getObject(column, OffsetDateTime.class);
        return at == null ? null : at.toInstant();
    }
}
