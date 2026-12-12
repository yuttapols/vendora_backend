package com.vendora.catalog.service;

import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Whitelist of sort keys for GET /products. Only these fixed SQL fragments ever reach the query.
final class ProductSort {

    private static final Pattern FORMAT = Pattern.compile("(\\w+)(?:,(asc|desc))?");
    private static final Map<String, String> COLUMNS = Map.of(
            "sortOrder", "p.sort_order",
            "name", "p.name",
            "priceSatang", "p.price_satang",
            "updatedAt", "p.updated_at",
            "stockQty", "p.stock_qty");

    private ProductSort() {}

    // Ties are broken by id so pages never overlap.
    static String orderBy(String sort) {
        if (sort == null || sort.isBlank()) {
            return "p.sort_order ASC, p.id ASC";
        }
        Matcher m = FORMAT.matcher(sort.strip());
        String column = m.matches() ? COLUMNS.get(m.group(1)) : null;
        if (column == null) {
            throw new InvalidFieldsException(List.of(new InvalidField("sort", "Pattern", "validation.oneOf")));
        }
        String direction = "desc".equals(m.group(2)) ? "DESC" : "ASC";
        return column + " " + direction + ", p.id ASC";
    }
}
