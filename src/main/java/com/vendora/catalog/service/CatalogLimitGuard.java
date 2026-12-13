package com.vendora.catalog.service;

import com.vendora.catalog.CatalogLimits;
import com.vendora.catalog.repository.CatalogQueries;
import com.vendora.catalog.repository.CatalogQueries.LiveCounts;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Service side of the per-shop limits (fix-plan-B §3.1). Locks the shop with the V12 key, then counts live rows.
// Must run in the caller's transaction so the lock lasts until its commit.
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class CatalogLimitGuard {

    private final CatalogQueries queries;

    public CatalogLimitGuard(CatalogQueries queries) {
        this.queries = queries;
    }

    public void addCategory(long cid) {
        LiveCounts now = lockAndCount(cid);
        check("CATEGORY", now.categories() + 1, CatalogLimits.MAX_CATEGORIES, 0);
    }

    // A new product with its option groups (POST /products).
    public void addProduct(long cid, int groups, int options) {
        LiveCounts now = lockAndCount(cid);
        check("PRODUCT", now.products() + 1, CatalogLimits.MAX_PRODUCTS, 0);
        check("OPTION_GROUP", now.groups() + groups, CatalogLimits.MAX_OPTION_GROUPS, now.groups());
        check("OPTION", now.options() + options, CatalogLimits.MAX_OPTIONS, now.options());
    }

    // Replacing one product's set: only a change that grows past the limit is refused, so a shop at the limit can
    // still rename, reorder or remove.
    public void replaceOptions(long cid, int oldGroups, int oldOptions, int newGroups, int newOptions) {
        LiveCounts now = lockAndCount(cid);
        check("OPTION_GROUP", now.groups() - oldGroups + newGroups, CatalogLimits.MAX_OPTION_GROUPS, now.groups());
        check("OPTION", now.options() - oldOptions + newOptions, CatalogLimits.MAX_OPTIONS, now.options());
    }

    private LiveCounts lockAndCount(long cid) {
        queries.lockCatalogLimits(cid);
        return queries.liveCounts(cid);
    }

    private static void check(String resource, long after, int limit, long before) {
        if (after > limit && after > before) {
            throw new BusinessException(ErrorCode.CATALOG_LIMIT_REACHED, Map.of("resource", resource, "limit", limit));
        }
    }
}
