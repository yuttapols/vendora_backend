package com.vendora.inventory.repository;

import com.vendora.common.web.Text;
import com.vendora.inventory.dto.StockItemDto;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// Read-only list of tracked, live products (schema.md §2.5). Writes to products go through catalog.StockLevels.
@Repository
public class StockListRepository {

    private final JdbcClient jdbc;

    public StockListRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // A list row and the image it points at; the image id never leaves the server.
    public record Row(StockItemDto item, Long imageId) {}

    public List<Row> page(long cid, boolean lowOnly, String q, int limit, long offset) {
        Map<String, Object> params = new HashMap<>();
        String where = where(cid, lowOnly, q, params);
        params.put("limit", limit);
        params.put("offset", offset);
        return jdbc.sql("""
                        SELECT p.id, p.name, p.name_en, p.category_id, p.is_available, p.stock_qty,
                               p.low_stock_threshold, p.image_id
                          FROM products p
                        """ + where + " ORDER BY p.name, p.id LIMIT :limit OFFSET :offset")
                .params(params)
                .query((rs, n) -> {
                    int qty = rs.getInt("stock_qty");
                    int threshold = rs.getInt("low_stock_threshold");
                    return new Row(
                            new StockItemDto(
                                    rs.getLong("id"),
                                    rs.getString("name"),
                                    rs.getString("name_en"),
                                    rs.getLong("category_id"),
                                    null,
                                    rs.getBoolean("is_available"),
                                    qty,
                                    threshold,
                                    qty <= threshold,
                                    qty == 0),
                            rs.getObject("image_id", Long.class));
                })
                .list();
    }

    public long count(long cid, boolean lowOnly, String q) {
        Map<String, Object> params = new HashMap<>();
        return jdbc.sql("SELECT count(*) FROM products p " + where(cid, lowOnly, q, params))
                .params(params)
                .query(Long.class)
                .single();
    }

    private static String where(long cid, boolean lowOnly, String q, Map<String, Object> params) {
        StringBuilder where =
                new StringBuilder(" WHERE p.company_id = :cid AND p.deleted_at IS NULL AND p.track_stock");
        params.put("cid", cid);
        if (lowOnly) {
            // Only added when asked, so the planner can use idx_products_low_stock.
            where.append(" AND p.stock_qty <= p.low_stock_threshold");
        }
        if (q != null) {
            where.append(" AND (p.name ILIKE :q ESCAPE '\\' OR p.name_en ILIKE :q ESCAPE '\\'"
                    + " OR p.sku ILIKE :q ESCAPE '\\')");
            params.put("q", Text.likeContains(q));
        }
        return where.toString();
    }
}
