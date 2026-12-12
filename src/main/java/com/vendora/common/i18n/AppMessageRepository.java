package com.vendora.common.i18n;

import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AppMessageRepository {

    public record Row(String key, String locale, String category, String message, Instant updatedAt) {}

    private final JdbcClient jdbc;

    public AppMessageRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Row> findAll() {
        return jdbc.sql("SELECT message_key, locale, category, message, updated_at FROM app_messages")
                .query((rs, n) -> new Row(
                        rs.getString("message_key"),
                        rs.getString("locale"),
                        rs.getString("category"),
                        rs.getString("message"),
                        rs.getTimestamp("updated_at").toInstant()))
                .list();
    }
}
