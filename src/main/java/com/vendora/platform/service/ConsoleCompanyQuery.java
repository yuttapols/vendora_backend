package com.vendora.platform.service;

import com.vendora.common.response.PageResponse;
import com.vendora.platform.dto.ConsoleCompanyRow;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

// Read-only listing across shops. SQL is built from fixed fragments; every value is a bound parameter.
@Component
public class ConsoleCompanyQuery {

    private final JdbcClient jdbc;

    public ConsoleCompanyQuery(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public PageResponse<ConsoleCompanyRow> list(String q, String status, String shopType, int page, int size) {
        List<String> where = new ArrayList<>(List.of("TRUE"));
        if (status != null) {
            where.add("c.status = :status");
        }
        if (shopType != null) {
            where.add("c.shop_type = :shopType");
        }
        String query = q == null || q.isBlank() ? null : q.strip();
        if (query != null) {
            where.add("(c.name ILIKE :contains ESCAPE '\\' OR c.slug::text LIKE :prefix ESCAPE '\\')");
        }
        String filter = " FROM companies c WHERE " + String.join(" AND ", where);
        long total = bind(jdbc.sql("SELECT count(*)" + filter), status, shopType, query)
                .query(Long.class)
                .single();
        List<ConsoleCompanyRow> rows = bind(
                        jdbc.sql("""
                                SELECT c.id, c.slug, c.name, c.shop_type, c.status, c.is_published, c.created_at,
                                       (SELECT u.email FROM users u
                                        WHERE u.company_id = c.id AND u.role = 'ADMIN_COMPANY'
                                        ORDER BY u.id LIMIT 1) AS owner_email
                                """ + filter + " ORDER BY c.id DESC LIMIT :size OFFSET :offset"),
                        status,
                        shopType,
                        query)
                .param("size", size)
                .param("offset", (long) page * size)
                .query((rs, n) -> new ConsoleCompanyRow(
                        rs.getLong("id"),
                        rs.getString("slug"),
                        rs.getString("name"),
                        rs.getString("shop_type"),
                        rs.getString("status"),
                        rs.getBoolean("is_published"),
                        rs.getString("owner_email"),
                        rs.getTimestamp("created_at").toInstant()))
                .list();
        return new PageResponse<>(rows, page, size, total);
    }

    private static JdbcClient.StatementSpec bind(
            JdbcClient.StatementSpec spec, String status, String shopType, String query) {
        if (status != null) {
            spec = spec.param("status", status);
        }
        if (shopType != null) {
            spec = spec.param("shopType", shopType);
        }
        if (query != null) {
            String escaped = escapeLike(query);
            spec = spec.param("contains", "%" + escaped + "%").param("prefix", escaped.toLowerCase(Locale.ROOT) + "%");
        }
        return spec;
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
