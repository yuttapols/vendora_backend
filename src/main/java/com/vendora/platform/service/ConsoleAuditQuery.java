package com.vendora.platform.service;

import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.response.CursorResponse;
import com.vendora.platform.dto.AuditLogDto;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

// Keyset paging on (created_at, id) DESC: stable while new rows keep arriving.
@Component
public class ConsoleAuditQuery {

    static final int PAGE_SIZE = 50;

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public ConsoleAuditQuery(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public CursorResponse<AuditLogDto> list(Long companyId, String action, Instant from, Instant to, String cursor) {
        List<String> where = new ArrayList<>(List.of("TRUE"));
        if (companyId != null) {
            where.add("company_id = :companyId");
        }
        if (action != null) {
            where.add("action = :action");
        }
        if (from != null) {
            where.add("created_at >= :from");
        }
        if (to != null) {
            where.add("created_at < :to");
        }
        Position after = cursor == null ? null : decode(cursor);
        if (after != null) {
            where.add("(created_at, id) < (:afterAt, :afterId)");
        }
        JdbcClient.StatementSpec spec =
                jdbc.sql("""
                SELECT id, company_id, actor_type, actor_id, action, entity_type, entity_id, detail::text AS detail,
                       host(ip) AS ip, created_at
                FROM audit_logs WHERE """ + " " + String.join(" AND ", where) + " ORDER BY created_at DESC, id DESC LIMIT :limit");
        if (companyId != null) {
            spec = spec.param("companyId", companyId);
        }
        if (action != null) {
            spec = spec.param("action", action);
        }
        if (from != null) {
            spec = spec.param("from", from.atOffset(ZoneOffset.UTC));
        }
        if (to != null) {
            spec = spec.param("to", to.atOffset(ZoneOffset.UTC));
        }
        if (after != null) {
            spec = spec.param("afterAt", after.at().atOffset(ZoneOffset.UTC)).param("afterId", after.id());
        }
        List<AuditLogDto> rows =
                spec.param("limit", PAGE_SIZE + 1).query(this::row).list();
        if (rows.size() <= PAGE_SIZE) {
            return new CursorResponse<>(rows, null);
        }
        List<AuditLogDto> page = rows.subList(0, PAGE_SIZE);
        AuditLogDto last = page.getLast();
        return new CursorResponse<>(List.copyOf(page), encode(new Position(last.createdAt(), last.id())));
    }

    private record Position(Instant at, long id) {}

    private AuditLogDto row(ResultSet rs, int n) throws SQLException {
        String detail = rs.getString("detail");
        return new AuditLogDto(
                rs.getLong("id"),
                (Long) rs.getObject("company_id", Long.class),
                rs.getString("actor_type"),
                (Long) rs.getObject("actor_id", Long.class),
                rs.getString("action"),
                rs.getString("entity_type"),
                (Long) rs.getObject("entity_id", Long.class),
                detail == null ? null : readMap(detail),
                rs.getString("ip"),
                rs.getTimestamp("created_at").toInstant());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> readMap(String detail) {
        return json.readValue(detail, Map.class);
    }

    private static String encode(Position p) {
        long micros = ChronoUnit.MICROS.between(Instant.EPOCH, p.at());
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString((micros + ":" + p.id()).getBytes(StandardCharsets.UTF_8));
    }

    private static Position decode(String cursor) {
        try {
            String[] parts = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8).split(":");
            return new Position(
                    Instant.EPOCH.plus(Long.parseLong(parts[0]), ChronoUnit.MICROS), Long.parseLong(parts[1]));
        } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException e) {
            throw new InvalidFieldsException(List.of(new InvalidField("cursor", "Pattern", "validation.oneOf")));
        }
    }
}
