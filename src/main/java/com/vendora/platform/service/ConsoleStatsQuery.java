package com.vendora.platform.service;

import com.vendora.platform.dto.ConsoleDashboardDto;
import com.vendora.platform.dto.ConsoleSystemDto;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class ConsoleStatsQuery {

    private static final Logger log = LoggerFactory.getLogger(ConsoleStatsQuery.class);

    private final JdbcClient jdbc;
    private final StringRedisTemplate redis;
    private final Clock clock;

    public ConsoleStatsQuery(JdbcClient jdbc, StringRedisTemplate redis, Clock clock) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.clock = clock;
    }

    public ConsoleDashboardDto dashboard() {
        long newShops = jdbc.sql("SELECT count(*) FROM companies WHERE created_at >= :since")
                .param("since", clock.instant().minus(Duration.ofDays(7)).atOffset(ZoneOffset.UTC))
                .query(Long.class)
                .single();
        return new ConsoleDashboardDto(
                counts("SELECT status, count(*) FROM companies GROUP BY status"),
                counts("SELECT shop_type, count(*) FROM companies GROUP BY shop_type"),
                newShops,
                0,
                jdbc.sql("SELECT count(*) FROM notification_outbox WHERE status = 'DEAD'")
                        .query(Long.class)
                        .single());
    }

    // Each check reports DOWN instead of failing the whole page.
    public ConsoleSystemDto system() {
        String db;
        long size = 0;
        Map<String, Long> outbox = Map.of();
        try {
            size = jdbc.sql("SELECT pg_database_size(current_database())")
                    .query(Long.class)
                    .single();
            outbox = counts("SELECT status, count(*) FROM notification_outbox GROUP BY status");
            db = "UP";
        } catch (DataAccessException e) {
            log.warn("Console DB check failed: {}", e.getMessage());
            db = "DOWN";
        }
        return new ConsoleSystemDto(db, redisStatus(), size, outbox, 0);
    }

    private String redisStatus() {
        try {
            String pong = redis.execute((RedisCallback<String>) RedisConnection::ping);
            return "PONG".equalsIgnoreCase(pong) ? "UP" : "DOWN";
        } catch (DataAccessException e) {
            log.warn("Console Redis check failed: {}", e.getMessage());
            return "DOWN";
        }
    }

    private Map<String, Long> counts(String sql) {
        Map<String, Long> result = new TreeMap<>();
        jdbc.sql(sql).query(rs -> {
            result.put(rs.getString(1), rs.getLong(2));
        });
        return result;
    }
}
