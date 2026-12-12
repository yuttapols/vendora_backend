package com.vendora.common.tenant;

import com.vendora.common.config.VendoraProperties;
import com.vendora.company.service.SlugPolicy;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

// Misses are not cached, so a newly created shop is visible at once.
@Component
public class CachedShopSlugResolver implements ShopSlugResolver {

    private static final Logger log = LoggerFactory.getLogger(CachedShopSlugResolver.class);

    private final StringRedisTemplate redis;
    private final JdbcClient jdbc;
    private final Duration ttl;

    public CachedShopSlugResolver(StringRedisTemplate redis, JdbcClient jdbc, VendoraProperties props) {
        this.redis = redis;
        this.jdbc = jdbc;
        this.ttl = props.cache().slugTtl();
    }

    @Override
    public Optional<Long> companyIdOf(String raw) {
        String slug = SlugPolicy.normalize(raw);
        if (SlugPolicy.check(slug).isPresent()) {
            return Optional.empty();
        }
        try {
            String cached = redis.opsForValue().get(key(slug));
            if (cached != null) {
                return Optional.of(Long.valueOf(cached));
            }
        } catch (DataAccessException e) {
            log.warn("Redis read failed for {}, using DB: {}", key(slug), e.getMessage());
            return load(slug);
        }
        Optional<Long> companyId = load(slug);
        companyId.ifPresent(id -> {
            try {
                redis.opsForValue().set(key(slug), id.toString(), ttl);
            } catch (DataAccessException e) {
                log.warn("Redis write failed for {}: {}", key(slug), e.getMessage());
            }
        });
        return companyId;
    }

    @Override
    public void evict(String slug) {
        try {
            redis.delete(key(slug));
        } catch (DataAccessException e) {
            log.warn("Redis evict failed for {}; it expires within {}", key(slug), ttl);
        }
    }

    private Optional<Long> load(String slug) {
        return jdbc.sql("SELECT id FROM companies WHERE slug = :slug")
                .param("slug", slug)
                .query(Long.class)
                .optional();
    }

    private static String key(String slug) {
        return "slug:" + slug;
    }
}
