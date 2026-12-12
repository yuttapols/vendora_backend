package com.vendora.common.security;

import com.vendora.common.config.VendoraProperties;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

// Redis is only a cache; the DB value always wins when Redis is missing or down.
@Component
public class TokenVersionCache {

    private static final Logger log = LoggerFactory.getLogger(TokenVersionCache.class);
    static final int UNKNOWN = -1;

    private final StringRedisTemplate redis;
    private final JdbcClient jdbc;
    private final Duration ttl;

    public TokenVersionCache(StringRedisTemplate redis, JdbcClient jdbc, VendoraProperties props) {
        this.redis = redis;
        this.jdbc = jdbc;
        this.ttl = props.cache().tokenVersionTtl();
    }

    public int current(PrincipalType type, long id) {
        String key = key(type, id);
        try {
            String cached = redis.opsForValue().get(key);
            if (cached != null) {
                return Integer.parseInt(cached);
            }
        } catch (DataAccessException e) {
            log.warn("Redis read failed for {}, using DB: {}", key, e.getMessage());
            return load(type, id).orElse(UNKNOWN);
        }
        Optional<Integer> fromDb = load(type, id);
        fromDb.ifPresent(tv -> write(key, tv));
        return fromDb.orElse(UNKNOWN);
    }

    // Skips the cache: used where an outdated value would open a session.
    public boolean isLatest(CurrentPrincipal principal) {
        return load(principal.type(), principal.id()).orElse(UNKNOWN) == principal.tokenVersion();
    }

    // Returns the new version.
    public int bump(PrincipalType type, long id) {
        String sql = switch (type) {
            case STAFF -> "UPDATE users SET token_version = token_version + 1 WHERE id = :id RETURNING token_version";
            case CUSTOMER ->
                "UPDATE customers SET token_version = token_version + 1 WHERE id = :id RETURNING token_version";
        };
        Optional<Integer> next =
                jdbc.sql(sql).param("id", id).query(Integer.class).optional();
        if (next.isEmpty()) {
            return UNKNOWN;
        }
        String key = key(type, id);
        log.info("Token version bumped for {} to {}", key, next.get());
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    write(key, next.get());
                }
            });
        } else {
            write(key, next.get());
        }
        return next.get();
    }

    private Optional<Integer> load(PrincipalType type, long id) {
        String sql = switch (type) {
            case STAFF -> "SELECT token_version FROM users WHERE id = :id";
            case CUSTOMER -> "SELECT token_version FROM customers WHERE id = :id";
        };
        return jdbc.sql(sql).param("id", id).query(Integer.class).optional();
    }

    private void write(String key, int value) {
        try {
            redis.opsForValue().set(key, String.valueOf(value), ttl);
        } catch (DataAccessException e) {
            log.warn("Redis write failed for {}: {}", key, e.getMessage());
            deleteQuietly(key);
        }
    }

    private void deleteQuietly(String key) {
        try {
            redis.delete(key);
        } catch (DataAccessException ignored) {
            log.warn("Redis delete failed for {}; cached value expires by TTL", key);
        }
    }

    private static String key(PrincipalType type, long id) {
        return "tv:" + type.name() + ":" + id;
    }
}
