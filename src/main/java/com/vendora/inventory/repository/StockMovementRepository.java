package com.vendora.inventory.repository;

import com.vendora.common.response.TimeCursor;
import com.vendora.inventory.dto.MovementFilter;
import com.vendora.inventory.dto.StockMovementDto;
import com.vendora.inventory.dto.StockMovementDto.Actor;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// stock_movements is append-only (V10 revokes UPDATE and DELETE). Reads join products and users
// read-only, with company_id on every table (design §2.4, schema.md §2.6).
@Repository
public class StockMovementRepository {

    private final JdbcClient jdbc;

    public StockMovementRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // orderId is set for ORDER_ACCEPTED and ORDER_CANCELLED only, and userId is null for system changes.
    public long insert(
            long cid,
            long productId,
            int change,
            int after,
            String reason,
            Long orderId,
            String note,
            Long userId,
            Instant at) {
        return jdbc.sql("""
                        INSERT INTO stock_movements (company_id, product_id, qty_change, qty_after, reason, order_id, note,
                                                     created_by_user_id, created_at)
                        VALUES (:cid, :pid, :change, :after, :reason, :orderId, :note, :userId, :at)
                        RETURNING id
                        """)
                .param("cid", cid)
                .param("pid", productId)
                .param("change", change)
                .param("after", after)
                .param("reason", reason)
                .param("orderId", orderId, Types.BIGINT)
                .param("note", note, Types.VARCHAR)
                .param("userId", userId, Types.BIGINT)
                .param("at", at.atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .single();
    }

    public record Taken(long productId, long orderId, int quantity) {}

    // What the orders really took and have not given back yet. The order lines may say something else: stock tracking
    // can be switched on or off between accepting and cancelling. Sorted by product, the order in which stock is
    // locked.
    public List<Taken> takenByOrders(long cid, Collection<Long> orderIds) {
        return jdbc.sql("""
                        SELECT product_id, order_id, -SUM(qty_change) AS qty
                          FROM stock_movements
                         WHERE company_id = :cid AND order_id = ANY(CAST(:orderIds AS bigint[]))
                         GROUP BY product_id, order_id
                        HAVING SUM(qty_change) < 0
                         ORDER BY product_id, order_id
                        """)
                .param("cid", cid)
                .param("orderIds", orderIds.toArray(Long[]::new))
                .query((rs, n) -> new Taken(rs.getLong("product_id"), rs.getLong("order_id"), rs.getInt("qty")))
                .list();
    }

    // Newest first; asks for one row more than limit so the caller knows whether a next page exists.
    public List<StockMovementDto> page(long cid, MovementFilter f, TimeCursor after, int limit) {
        StringBuilder sql = new StringBuilder("""
                SELECT m.id, m.product_id, p.name AS product_name, m.qty_change, m.qty_after, m.reason, m.note,
                       m.order_id, m.created_by_user_id, u.full_name, m.created_at
                  FROM stock_movements m
                  JOIN products p ON p.company_id = m.company_id AND p.id = m.product_id
                  LEFT JOIN users u ON u.id = m.created_by_user_id AND u.company_id = m.company_id
                 WHERE m.company_id = :cid
                """);
        Map<String, Object> params = new HashMap<>();
        params.put("cid", cid);
        if (f.productId() != null) {
            sql.append(" AND m.product_id = :productId");
            params.put("productId", f.productId());
        }
        if (f.reason() != null) {
            sql.append(" AND m.reason = :reason");
            params.put("reason", f.reason());
        }
        if (f.from() != null) {
            sql.append(" AND m.created_at >= :from");
            params.put("from", f.from().atOffset(ZoneOffset.UTC));
        }
        if (f.to() != null) {
            sql.append(" AND m.created_at < :to");
            params.put("to", f.to().atOffset(ZoneOffset.UTC));
        }
        if (after != null) {
            sql.append(" AND (m.created_at, m.id) < (:cursorAt, :cursorId)");
            params.put("cursorAt", after.at().atOffset(ZoneOffset.UTC));
            params.put("cursorId", after.id());
        }
        sql.append(" ORDER BY m.created_at DESC, m.id DESC LIMIT :limit");
        params.put("limit", limit + 1);
        return jdbc.sql(sql.toString())
                .params(params)
                .query((rs, n) -> {
                    long by = rs.getLong("created_by_user_id");
                    Actor actor = rs.wasNull() ? null : new Actor(by, rs.getString("full_name"));
                    long orderId = rs.getLong("order_id");
                    Long order = rs.wasNull() ? null : orderId;
                    return new StockMovementDto(
                            rs.getLong("id"),
                            rs.getLong("product_id"),
                            rs.getString("product_name"),
                            rs.getInt("qty_change"),
                            rs.getInt("qty_after"),
                            rs.getString("reason"),
                            rs.getString("note"),
                            order,
                            actor,
                            rs.getObject("created_at", OffsetDateTime.class).toInstant());
                })
                .list();
    }

    // Includes deleted products: the history must still name them (design §2.4 item 17).
    public boolean productExists(long cid, long productId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM products WHERE company_id = :cid AND id = :pid)")
                .param("cid", cid)
                .param("pid", productId)
                .query(Boolean.class)
                .single();
    }
}
