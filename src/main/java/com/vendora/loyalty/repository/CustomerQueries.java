package com.vendora.loyalty.repository;

import com.vendora.common.response.TimeCursor;
import com.vendora.common.search.HistoryQuery;
import com.vendora.loyalty.dto.CustomerRow;
import com.vendora.loyalty.dto.MyPointRow;
import com.vendora.loyalty.dto.PointRow;
import com.vendora.loyalty.model.PointType;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// The member list and the points history (design ITER6 §9). company_id is in every statement: @TenantId does not
// apply here. Rows come unmasked; the service masks them for an employee.
@Repository
public class CustomerQueries {

    // A member with the language, which only the detail shows.
    public record Detail(CustomerRow row, String locale) {}

    private static final String COLUMNS = """
            c.id, c.display_name, c.phone, c.email, c.points_balance, c.status, c.created_at, c.last_login_at, c.locale
            """;

    private final JdbcClient jdbc;

    public CustomerQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // CU1: newest first, (created_at, id) keyset. limit is one more than the page, to know if a next page exists.
    public List<CustomerRow> page(long cid, HistoryQuery.Search search, TimeCursor after, int limit) {
        Map<String, Object> params = new HashMap<>();
        params.put("cid", cid);
        params.put("limit", limit);
        StringBuilder sql = new StringBuilder("SELECT " + COLUMNS + " FROM customers c WHERE c.company_id = :cid");
        if (search != null) {
            sql.append(" AND ").append(search.memberCondition("c.phone", "c.display_name", "c.email", params));
        }
        if (after != null) {
            sql.append(" AND (c.created_at, c.id) < (:afterAt, :afterId)");
            params.put("afterAt", after.at().atOffset(ZoneOffset.UTC));
            params.put("afterId", after.id());
        }
        sql.append(" ORDER BY c.created_at DESC, c.id DESC LIMIT :limit");
        return jdbc.sql(sql.toString()).params(params).query((rs, n) -> row(rs)).list();
    }

    public Optional<Detail> detail(long cid, long customerId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM customers c WHERE c.company_id = :cid AND c.id = :id")
                .param("cid", cid)
                .param("id", customerId)
                .query((rs, n) -> new Detail(row(rs), rs.getString("locale")))
                .optional();
    }

    // CU3: newest first, with the name of the staff who adjusted by hand (users of the same shop only).
    public List<PointRow> history(long cid, long customerId, TimeCursor after, int limit) {
        return historySql(
                cid,
                customerId,
                after,
                limit,
                (rs, n) -> new PointRow(
                        rs.getLong("id"),
                        rs.getString("type"),
                        rs.getInt("points"),
                        rs.getInt("balance_after"),
                        rs.getString("ref_label"),
                        rs.getString("note"),
                        rs.getString("created_by_name"),
                        instant(rs, "created_at")));
    }

    // CP1: the member's own rows. id is for the cursor only and never leaves the server.
    public record MyRow(long id, MyPointRow row) {}

    public List<MyRow> myHistory(long cid, long customerId, TimeCursor after, int limit) {
        return historySql(cid, customerId, after, limit, (rs, n) -> {
            String type = rs.getString("type");
            return new MyRow(
                    rs.getLong("id"),
                    new MyPointRow(
                            type,
                            rs.getInt("points"),
                            rs.getInt("balance_after"),
                            rs.getString("ref_label"),
                            PointType.ADJUST.name().equals(type) ? rs.getString("note") : null,
                            instant(rs, "created_at")));
        });
    }

    private <T> List<T> historySql(long cid, long customerId, TimeCursor after, int limit, RowMapper<T> mapper) {
        Map<String, Object> params = new HashMap<>();
        params.put("cid", cid);
        params.put("customerId", customerId);
        params.put("limit", limit);
        StringBuilder sql = new StringBuilder("""
                SELECT t.id, t.type, t.points, t.balance_after, t.ref_label, t.note, t.created_at,
                       u.full_name AS created_by_name
                  FROM point_transactions t
                  LEFT JOIN users u ON u.id = t.created_by_user_id AND u.company_id = t.company_id
                 WHERE t.company_id = :cid AND t.customer_id = :customerId
                """);
        if (after != null) {
            sql.append(" AND (t.created_at, t.id) < (:afterAt, :afterId)");
            params.put("afterAt", after.at().atOffset(ZoneOffset.UTC));
            params.put("afterId", after.id());
        }
        sql.append(" ORDER BY t.created_at DESC, t.id DESC LIMIT :limit");
        return jdbc.sql(sql.toString()).params(params).query(mapper).list();
    }

    private static CustomerRow row(ResultSet rs) throws SQLException {
        return new CustomerRow(
                rs.getLong("id"),
                rs.getString("display_name"),
                rs.getString("phone"),
                rs.getString("email"),
                rs.getInt("points_balance"),
                rs.getString("status"),
                instant(rs, "created_at"),
                instant(rs, "last_login_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime at = rs.getObject(column, OffsetDateTime.class);
        return at == null ? null : at.toInstant();
    }
}
