package com.vendora.catalog.repository;

import com.vendora.catalog.CatalogLimits;
import java.util.Collection;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// The two catalog reads of the storefront menu (schema.md §2.8). Every table is filtered by company_id = :cid.
@Repository
public class MenuQueries {

    private static final Logger log = LoggerFactory.getLogger(MenuQueries.class);

    public record ProductRow(
            long categoryId,
            String categoryName,
            String categoryNameEn,
            long id,
            String name,
            String nameEn,
            String description,
            String descriptionEn,
            long priceSatang,
            Long fullPriceSatang,
            Long imageId,
            boolean available,
            boolean trackStock,
            int stockQty) {}

    public record OptionRow(
            long productId,
            long groupId,
            String groupName,
            String groupNameEn,
            int minSelect,
            int maxSelect,
            long optionId,
            String optionName,
            String optionNameEn,
            long priceDeltaSatang,
            boolean available) {}

    private final JdbcClient jdbc;

    public MenuQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // BR-P2: live products in active, live categories. The inner join drops empty categories (Q3).
    // Never more than the shop limit, even if it was bypassed (fix-plan-B §4.2): one extra row tells.
    public List<ProductRow> products(long cid) {
        List<ProductRow> rows = jdbc.sql("""
                        SELECT c.id AS category_id, c.name AS category_name, c.name_en AS category_name_en,
                               p.id, p.name, p.name_en, p.description, p.description_en, p.price_satang,
                               p.full_price_satang, p.image_id,
                               p.is_available, p.track_stock, p.stock_qty
                          FROM categories c
                          JOIN products p
                            ON p.company_id = c.company_id AND p.category_id = c.id AND p.deleted_at IS NULL
                         WHERE c.company_id = :cid AND c.is_active AND c.deleted_at IS NULL
                         ORDER BY c.sort_order, c.id, p.sort_order, p.id
                         LIMIT :limit
                        """)
                .param("cid", cid)
                .param("limit", CatalogLimits.MAX_PRODUCTS + 1)
                .query((rs, n) -> new ProductRow(
                        rs.getLong("category_id"),
                        rs.getString("category_name"),
                        rs.getString("category_name_en"),
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("name_en"),
                        rs.getString("description"),
                        rs.getString("description_en"),
                        rs.getLong("price_satang"),
                        rs.getObject("full_price_satang", Long.class),
                        rs.getObject("image_id", Long.class),
                        rs.getBoolean("is_available"),
                        rs.getBoolean("track_stock"),
                        rs.getInt("stock_qty")))
                .list();
        return capped(rows, CatalogLimits.MAX_PRODUCTS, cid, "products");
    }

    // Live groups with their live options. A group with no live option left is not returned (Q12).
    // Capped like products: groups come from option rows, so they stay under the limit too.
    public List<OptionRow> options(long cid, Collection<Long> productIds) {
        List<OptionRow> rows = jdbc.sql("""
                        SELECT g.product_id, g.id AS group_id, g.name AS group_name, g.name_en AS group_name_en,
                               g.min_select, g.max_select, o.id AS option_id, o.name AS option_name,
                               o.name_en AS option_name_en, o.price_delta_satang, o.is_available
                          FROM option_groups g
                          JOIN options o
                            ON o.company_id = g.company_id AND o.option_group_id = g.id AND o.deleted_at IS NULL
                         WHERE g.company_id = :cid AND g.deleted_at IS NULL AND g.product_id = ANY(CAST(:ids AS bigint[]))
                         ORDER BY g.product_id, g.sort_order, g.id, o.sort_order, o.id
                         LIMIT :limit
                        """)
                .param("cid", cid)
                .param("limit", CatalogLimits.MAX_OPTIONS + 1)
                .param("ids", productIds.toArray(Long[]::new))
                .query((rs, n) -> new OptionRow(
                        rs.getLong("product_id"),
                        rs.getLong("group_id"),
                        rs.getString("group_name"),
                        rs.getString("group_name_en"),
                        rs.getInt("min_select"),
                        rs.getInt("max_select"),
                        rs.getLong("option_id"),
                        rs.getString("option_name"),
                        rs.getString("option_name_en"),
                        rs.getLong("price_delta_satang"),
                        rs.getBoolean("is_available")))
                .list();
        return capped(rows, CatalogLimits.MAX_OPTIONS, cid, "options");
    }

    private static <T> List<T> capped(List<T> rows, int limit, long cid, String what) {
        if (rows.size() <= limit) {
            return rows;
        }
        log.error("Menu of company {} has more than {} {}; truncated", cid, limit, what);
        return rows.subList(0, limit);
    }
}
