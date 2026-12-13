package com.vendora.catalog.repository;

import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// Products as an order needs them, straight from the database. Hidden rows come back marked, not dropped.
@Repository
public class OrderCatalogQueries {

    // listed: not deleted and in a live, active category, i.e. the customer can see it in the menu.
    public record Row(
            long id,
            String name,
            String nameEn,
            long priceSatang,
            Long fullPriceSatang,
            boolean listed,
            boolean available,
            boolean trackStock,
            int stockQty) {}

    private final JdbcClient jdbc;

    public OrderCatalogQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Row> products(long cid, Collection<Long> ids) {
        return jdbc.sql("""
                        SELECT p.id, p.name, p.name_en, p.price_satang, p.full_price_satang, p.is_available,
                               p.track_stock, p.stock_qty,
                               p.deleted_at IS NULL AND c.deleted_at IS NULL AND c.is_active AS listed
                          FROM products p
                          JOIN categories c ON c.company_id = p.company_id AND c.id = p.category_id
                         WHERE p.company_id = :cid AND p.id = ANY(CAST(:ids AS bigint[]))
                        """)
                .param("cid", cid)
                .param("ids", ids.toArray(Long[]::new))
                .query((rs, n) -> new Row(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("name_en"),
                        rs.getLong("price_satang"),
                        rs.getObject("full_price_satang", Long.class),
                        rs.getBoolean("listed"),
                        rs.getBoolean("is_available"),
                        rs.getBoolean("track_stock"),
                        rs.getInt("stock_qty")))
                .list();
    }
}
