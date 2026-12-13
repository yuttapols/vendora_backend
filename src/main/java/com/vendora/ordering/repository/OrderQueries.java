package com.vendora.ordering.repository;

import com.vendora.common.response.TimeCursor;
import com.vendora.common.search.HistoryQuery;
import com.vendora.ordering.dto.AdminOrderRow;
import com.vendora.ordering.dto.MyOrderDto;
import com.vendora.ordering.model.AdminOrderFilter;
import com.vendora.ordering.model.OrderActor;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// Order lists and the SQL that JPA cannot express. company_id is in every statement: @TenantId does not apply here.
@Repository
public class OrderQueries {

    // id never leaves the server; the list needs it for the next cursor.
    public record MyOrderRow(long id, MyOrderDto order) {}

    private static final String ITEM_COUNT = """
            (SELECT COALESCE(SUM(i.quantity), 0) FROM order_items i
              WHERE i.company_id = o.company_id AND i.order_id = o.id) AS item_count
            """;

    private final JdbcClient jdbc;

    public OrderQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // Requests with the same key wait here until the first one commits (design ITER3 §5).
    public void lockIdempotencyKey(long cid, UUID key) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('vendora.order:' || :cid || ':' || :key, 0))")
                .param("cid", cid)
                .param("key", key.toString())
                .query((rs, n) -> 1)
                .list();
    }

    // Customers belong to the loyalty module, which ordering may not call; the name is all an order needs.
    public Optional<String> memberName(long cid, long customerId) {
        return jdbc.sql("SELECT display_name FROM customers WHERE company_id = :cid AND id = :id")
                .param("cid", cid)
                .param("id", customerId)
                .query(String.class)
                .optional();
    }

    // Newest first; asks for one row more than size so the caller knows whether a next page exists.
    public List<AdminOrderRow> adminPage(long cid, AdminOrderFilter filter, TimeCursor after, int size) {
        StringBuilder sql = new StringBuilder("""
                SELECT o.id, o.version, o.bill_id, o.channel, o.queue_no, t.name AS table_name, o.round_no, o.status,
                       o.guest_name, o.subtotal_satang, b.payment_status, b.preferred_payment_method, o.placed_at,
                       o.accepted_at, o.ready_at, o.finished_at, o.note,
                """).append(ITEM_COUNT).append("""
                  FROM orders o
                  JOIN bills b ON b.company_id = o.company_id AND b.id = o.bill_id
                  LEFT JOIN dining_tables t ON t.company_id = o.company_id AND t.id = o.table_id
                 WHERE o.company_id = :cid
                """);
        Map<String, Object> params = new HashMap<>();
        params.put("cid", cid);
        if (!filter.statuses().isEmpty()) {
            sql.append(" AND o.status IN (:statuses)");
            params.put("statuses", filter.statuses());
        }
        if (filter.channel() != null) {
            sql.append(" AND o.channel = :channel");
            params.put("channel", filter.channel());
        }
        if (!filter.paymentStatuses().isEmpty()) {
            sql.append(" AND b.payment_status IN (:paymentStatuses)");
            params.put("paymentStatuses", filter.paymentStatuses());
        }
        HistoryQuery.Range range = filter.range();
        if (range.from() != null) {
            sql.append(" AND o.placed_at >= :fromAt");
            params.put("fromAt", range.from().atOffset(ZoneOffset.UTC));
        }
        if (range.to() != null) {
            sql.append(" AND o.placed_at < :toAt");
            params.put("toAt", range.to().atOffset(ZoneOffset.UTC));
        }
        if (filter.search() != null) {
            // Values go in as parameters; only the fixed column names are part of the SQL text.
            sql.append(" AND ")
                    .append(filter.search().condition("o.queue_no", "o.guest_phone", "o.guest_name", "t.name", params));
        }
        page(sql, params, after, size);
        return jdbc.sql(sql.toString())
                .params(params)
                .query((rs, n) -> new AdminOrderRow(
                        rs.getLong("id"),
                        rs.getInt("version"),
                        rs.getLong("bill_id"),
                        rs.getString("channel"),
                        rs.getString("queue_no"),
                        rs.getString("table_name"),
                        rs.getObject("round_no", Integer.class),
                        rs.getString("status"),
                        rs.getString("guest_name"),
                        rs.getLong("subtotal_satang"),
                        rs.getInt("item_count"),
                        rs.getString("payment_status"),
                        rs.getString("preferred_payment_method"),
                        rs.getObject("placed_at", OffsetDateTime.class).toInstant(),
                        instant(rs, "accepted_at"),
                        instant(rs, "ready_at"),
                        instant(rs, "finished_at"),
                        rs.getString("note"),
                        List.of()))
                .list();
    }

    private static java.time.Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime at = rs.getObject(column, OffsetDateTime.class);
        return at == null ? null : at.toInstant();
    }

    // A member sees the member's orders; a guest sees this device's orders that no member owns.
    public List<MyOrderRow> myPage(long cid, OrderActor actor, TimeCursor after, int size) {
        StringBuilder sql = new StringBuilder("""
                SELECT o.id, o.public_token, o.channel, o.queue_no, t.name AS table_name, o.status, o.subtotal_satang,
                       o.placed_at,
                """).append(ITEM_COUNT).append("""
                  FROM orders o
                  LEFT JOIN dining_tables t ON t.company_id = o.company_id AND t.id = o.table_id
                 WHERE o.company_id = :cid
                """);
        Map<String, Object> params = new HashMap<>();
        params.put("cid", cid);
        if (actor.isCustomer()) {
            sql.append(" AND o.customer_id = :customerId");
            params.put("customerId", actor.customerId());
        } else {
            sql.append(" AND o.guest_id = :guestId AND o.customer_id IS NULL");
            params.put("guestId", actor.guestId());
        }
        page(sql, params, after, size);
        return jdbc.sql(sql.toString())
                .params(params)
                .query((rs, n) -> new MyOrderRow(rs.getLong("id"), myOrder(rs)))
                .list();
    }

    private static MyOrderDto myOrder(ResultSet rs) throws SQLException {
        return new MyOrderDto(
                rs.getString("public_token"),
                rs.getString("channel"),
                rs.getString("queue_no"),
                rs.getString("table_name"),
                rs.getString("status"),
                rs.getLong("subtotal_satang"),
                rs.getInt("item_count"),
                rs.getObject("placed_at", OffsetDateTime.class).toInstant());
    }

    private static void page(StringBuilder sql, Map<String, Object> params, TimeCursor after, int size) {
        if (after != null) {
            sql.append(" AND (o.placed_at, o.id) < (:cursorAt, :cursorId)");
            params.put("cursorAt", after.at().atOffset(ZoneOffset.UTC));
            params.put("cursorId", after.id());
        }
        sql.append(" ORDER BY o.placed_at DESC, o.id DESC LIMIT :limit");
        params.put("limit", size + 1);
    }

    // BR-U7. Bills first, the same lock order as everywhere else. version stays: staff who have the order open did
    // not miss anything they need to see.
    public void linkGuest(long cid, UUID guestId, long customerId) {
        jdbc.sql("""
                        UPDATE bills SET customer_id = :customerId, guest_id = NULL
                         WHERE company_id = :cid AND guest_id = :guestId AND customer_id IS NULL
                        """)
                .param("customerId", customerId)
                .param("cid", cid)
                .param("guestId", guestId)
                .update();
        jdbc.sql("""
                        UPDATE orders SET customer_id = :customerId, guest_id = NULL
                         WHERE company_id = :cid AND guest_id = :guestId AND customer_id IS NULL
                        """)
                .param("customerId", customerId)
                .param("cid", cid)
                .param("guestId", guestId)
                .update();
    }
}
