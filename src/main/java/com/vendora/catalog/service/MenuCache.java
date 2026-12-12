package com.vendora.catalog.service;

import com.vendora.common.persistence.AfterCommit;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

// The storefront menu is cached under c:{cid}:menu:{ver}:{locale}. Changing the catalog bumps ver after the
// commit, so a request that read the old rows writes to a key nobody reads any more (design §5, C7).
@Component
public class MenuCache {

    private static final Logger log = LoggerFactory.getLogger(MenuCache.class);
    static final Duration VERSION_TTL = Duration.ofHours(24);

    private final StringRedisTemplate redis;

    public MenuCache(StringRedisTemplate redis) {
        this.redis = redis;
    }

    // Must be called inside the transaction that changes the catalog.
    public void invalidateAfterCommit(long companyId) {
        AfterCommit.run(() -> bump(companyId));
    }

    static String versionKey(long companyId) {
        return "c:" + companyId + ":menu:ver";
    }

    private void bump(long companyId) {
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                String key = versionKey(companyId);
                redis.opsForValue().increment(key);
                redis.expire(key, VERSION_TTL);
                return;
            } catch (DataAccessException e) {
                if (attempt == 2) {
                    log.error(
                            "Menu cache invalidation failed for company {}; menu may be stale until TTL: {}",
                            companyId,
                            e.getMessage());
                }
            }
        }
    }
}
