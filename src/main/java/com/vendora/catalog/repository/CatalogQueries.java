package com.vendora.catalog.repository;

import com.vendora.catalog.dto.CategoryDto;
import com.vendora.catalog.dto.ProductDto;
import com.vendora.catalog.dto.ProductFilter;
import com.vendora.common.web.Text;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// SQL for lists and set-based changes. Every statement filters by company_id = :cid (design §2, schema.md §2).
@Repository
public class CatalogQueries {

    private final JdbcClient jdbc;

    public CatalogQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------------- per-shop limits (fix-plan-B §3, V12)

    // Same key as the V12 triggers, held until the transaction ends: creates of one shop queue here instead of
    // racing each other into the trigger.
    public void lockCatalogLimits(long cid) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('vendora.catalog_limits:' || :cid, 0))")
                .param("cid", cid)
                .query((rs, n) -> 1)
                .list();
    }

    public record LiveCounts(long categories, long products, long groups, long options) {}

    public LiveCounts liveCounts(long cid) {
        return jdbc.sql("""
                        SELECT (SELECT count(*) FROM categories WHERE company_id = :cid AND deleted_at IS NULL) AS c,
                               (SELECT count(*) FROM products WHERE company_id = :cid AND deleted_at IS NULL) AS p,
                               (SELECT count(*) FROM option_groups WHERE company_id = :cid AND deleted_at IS NULL) AS g,
                               (SELECT count(*) FROM options WHERE company_id = :cid AND deleted_at IS NULL) AS o
                        """)
                .param("cid", cid)
                .query((rs, n) -> new LiveCounts(rs.getLong("c"), rs.getLong("p"), rs.getLong("g"), rs.getLong("o")))
                .single();
    }

    // Groups and options of deleted products are soft-deleted too, so they stop counting against the limits.
    // The rows stay for past orders (C4).
    public void deleteOptionGroupsOf(long cid, Collection<Long> productIds, Instant now) {
        if (productIds.isEmpty()) {
            return;
        }
        jdbc.sql("""
                        UPDATE options o SET deleted_at = :now
                          FROM option_groups g
                         WHERE g.company_id = :cid AND g.product_id IN (:ids)
                           AND o.company_id = g.company_id AND o.option_group_id = g.id AND o.deleted_at IS NULL
                        """)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .param("cid", cid)
                .param("ids", productIds)
                .update();
        jdbc.sql("""
                        UPDATE option_groups SET deleted_at = :now
                         WHERE company_id = :cid AND product_id IN (:ids) AND deleted_at IS NULL
                        """)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .param("cid", cid)
                .param("ids", productIds)
                .update();
    }

    // ---------------------------------------------------------------- categories

    public List<CategoryDto> categories(long cid) {
        return jdbc.sql("""
                        SELECT c.id, c.name, c.name_en, c.sort_order, c.is_active, count(p.id) AS item_count
                          FROM categories c
                          LEFT JOIN products p
                            ON p.company_id = c.company_id AND p.category_id = c.id AND p.deleted_at IS NULL
                         WHERE c.company_id = :cid AND c.deleted_at IS NULL
                         GROUP BY c.id
                         ORDER BY c.sort_order, c.id
                        """)
                .param("cid", cid)
                .query((rs, n) -> new CategoryDto(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("name_en"),
                        rs.getInt("sort_order"),
                        rs.getBoolean("is_active"),
                        rs.getLong("item_count")))
                .list();
    }

    public int nextCategorySort(long cid) {
        return jdbc.sql("""
                        SELECT coalesce(max(sort_order), 0) + 1 FROM categories
                         WHERE company_id = :cid AND deleted_at IS NULL
                        """).param("cid", cid).query(Integer.class).single();
    }

    public long liveProductCount(long cid, long categoryId) {
        return jdbc.sql("""
                        SELECT count(*) FROM products
                         WHERE company_id = :cid AND category_id = :cat AND deleted_at IS NULL
                        """)
                .param("cid", cid)
                .param("cat", categoryId)
                .query(Long.class)
                .single();
    }

    // Locked so a category created or deleted at the same time cannot make the new order incomplete.
    public Set<Long> lockLiveCategoryIds(long cid) {
        return Set.copyOf(jdbc.sql("""
                        SELECT id FROM categories WHERE company_id = :cid AND deleted_at IS NULL
                         ORDER BY id FOR UPDATE
                        """).param("cid", cid).query(Long.class).list());
    }

    public void reorderCategories(long cid, List<Long> ids, Instant now) {
        jdbc.sql("""
                        UPDATE categories c SET sort_order = v.ord, updated_at = :now
                          FROM unnest(CAST(:ids AS bigint[])) WITH ORDINALITY AS v(id, ord)
                         WHERE c.company_id = :cid AND c.id = v.id AND c.deleted_at IS NULL
                        """)
                .param("cid", cid)
                .param("ids", ids.toArray(Long[]::new))
                .param("now", now.atOffset(ZoneOffset.UTC))
                .update();
    }

    public boolean liveCategoryExists(long cid, long categoryId) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM categories
                                        WHERE company_id = :cid AND id = :id AND deleted_at IS NULL)
                        """)
                .param("cid", cid)
                .param("id", categoryId)
                .query(Boolean.class)
                .single();
    }

    // ---------------------------------------------------------------- products

    // A list row and the image it points at; the image id never leaves the server.
    public record ProductRow(ProductDto dto, Long imageId) {}

    // orderBy is a fixed fragment chosen from a whitelist by the caller, never user text.
    public List<ProductRow> products(long cid, ProductFilter filter, String orderBy, int limit, long offset) {
        Map<String, Object> params = new HashMap<>();
        String where = productWhere(cid, filter, params);
        params.put("limit", limit);
        params.put("offset", offset);
        return jdbc.sql("""
                        SELECT p.id, p.category_id, p.name, p.name_en, p.sku, p.price_satang, p.full_price_satang,
                               p.is_available,
                               p.track_stock, p.stock_qty, p.low_stock_threshold, p.sort_order, p.version, p.updated_at,
                               p.image_id
                          FROM products p
                        """ + where + " ORDER BY " + orderBy + " LIMIT :limit OFFSET :offset")
                .params(params)
                .query((rs, n) -> new ProductRow(summary(rs), rs.getObject("image_id", Long.class)))
                .list();
    }

    public long countProducts(long cid, ProductFilter filter) {
        Map<String, Object> params = new HashMap<>();
        String where = productWhere(cid, filter, params);
        return jdbc.sql("SELECT count(*) FROM products p " + where)
                .params(params)
                .query(Long.class)
                .single();
    }

    // Locks the rows so the whole bulk change sees the same set; returns the ids that are live in this shop.
    public Set<Long> lockLiveProducts(long cid, Collection<Long> ids) {
        return jdbc.sql("""
                        SELECT id FROM products
                         WHERE company_id = :cid AND id IN (:ids) AND deleted_at IS NULL
                         ORDER BY id FOR UPDATE
                        """).param("cid", cid).param("ids", ids).query(Long.class).list().stream()
                .collect(Collectors.toSet());
    }

    public int setAvailable(long cid, Collection<Long> ids, boolean available, Instant now) {
        return bulkUpdate("is_available = :value", cid, ids, available, now);
    }

    public int moveProducts(long cid, Collection<Long> ids, long categoryId, Instant now) {
        return bulkUpdate("category_id = :value", cid, ids, categoryId, now);
    }

    // Images of rows already locked by lockLiveProducts, read before the delete clears them.
    public List<Long> imageIds(long cid, Collection<Long> ids) {
        return jdbc.sql("""
                        SELECT image_id FROM products
                         WHERE company_id = :cid AND id IN (:ids) AND image_id IS NOT NULL
                        """)
                .param("cid", cid)
                .param("ids", ids)
                .query(Long.class)
                .list();
    }

    // Soft delete also lets go of the image (design §2.2 #11).
    public int deleteProducts(long cid, Collection<Long> ids, Instant now) {
        return bulkUpdate("deleted_at = :value, image_id = NULL", cid, ids, now.atOffset(ZoneOffset.UTC), now);
    }

    private int bulkUpdate(String set, long cid, Collection<Long> ids, Object value, Instant now) {
        return jdbc.sql("UPDATE products SET " + set + ", version = version + 1, updated_at = :now"
                        + " WHERE company_id = :cid AND id IN (:ids) AND deleted_at IS NULL")
                .param("value", value)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .param("cid", cid)
                .param("ids", ids)
                .update();
    }

    private static String productWhere(long cid, ProductFilter f, Map<String, Object> params) {
        StringBuilder where = new StringBuilder(" WHERE p.company_id = :cid AND p.deleted_at IS NULL");
        params.put("cid", cid);
        if (f.categoryId() != null) {
            where.append(" AND p.category_id = :categoryId");
            params.put("categoryId", f.categoryId());
        }
        if (f.available() != null) {
            where.append(" AND p.is_available = :available");
            params.put("available", f.available());
        }
        if (f.lowStock()) {
            // Written exactly like idx_products_low_stock so the index can be used.
            where.append(" AND p.track_stock AND p.stock_qty <= p.low_stock_threshold");
        }
        if (f.q() != null) {
            where.append(" AND (p.name ILIKE :q ESCAPE '\\' OR p.name_en ILIKE :q ESCAPE '\\'"
                    + " OR p.sku ILIKE :q ESCAPE '\\')");
            params.put("q", Text.likeContains(f.q()));
        }
        return where.toString();
    }

    private static ProductDto summary(ResultSet rs) throws SQLException {
        boolean track = rs.getBoolean("track_stock");
        int qty = rs.getInt("stock_qty");
        int threshold = rs.getInt("low_stock_threshold");
        return new ProductDto(
                rs.getLong("id"),
                rs.getLong("category_id"),
                rs.getString("name"),
                rs.getString("name_en"),
                null,
                null,
                rs.getString("sku"),
                rs.getLong("price_satang"),
                rs.getObject("full_price_satang", Long.class),
                null,
                null,
                rs.getBoolean("is_available"),
                track,
                qty,
                threshold,
                ProductDto.lowStock(track, qty, threshold),
                ProductDto.soldOut(track, qty),
                rs.getInt("sort_order"),
                rs.getInt("version"),
                rs.getObject("updated_at", java.time.OffsetDateTime.class).toInstant(),
                null);
    }
}
