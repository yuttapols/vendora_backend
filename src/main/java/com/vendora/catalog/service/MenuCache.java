package com.vendora.catalog.service;

import com.vendora.catalog.dto.MenuDto;
import com.vendora.common.config.VendoraProperties;
import com.vendora.common.persistence.AfterCommit;
import java.time.Duration;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

// The storefront menu is cached under c:{cid}:menu:{ver}:{locale}. Changing the catalog bumps ver after the
// commit, so a request that read the old rows writes to a key nobody reads any more (design §5, C7).
// cid comes from the resolved slug and locale is only th or en, so one shop can never fill another's key.
@Component
public class MenuCache {

    private static final Logger log = LoggerFactory.getLogger(MenuCache.class);
    static final Duration VERSION_TTL = Duration.ofHours(24);

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final Duration ttl;

    public MenuCache(StringRedisTemplate redis, JsonMapper json, VendoraProperties props) {
        this.redis = redis;
        this.json = json;
        this.ttl = props.cache().menuTtl();
    }

    // Must be called inside the transaction that changes the catalog.
    public void invalidateAfterCommit(long companyId) {
        AfterCommit.run(() -> bump(companyId));
    }

    // The version is read before the builder touches the database: a change that commits while the builder runs
    // bumps the version, so what the builder wrote is never read again.
    public MenuDto get(long companyId, String locale, Supplier<MenuDto> builder) {
        String key;
        String cached;
        try {
            String version = redis.opsForValue().get(versionKey(companyId));
            key = "c:" + companyId + ":menu:" + (version == null ? "0" : version) + ":" + locale;
            cached = redis.opsForValue().get(key);
        } catch (DataAccessException e) {
            log.warn("Menu cache read failed for company {}, using DB: {}", companyId, e.getMessage());
            return builder.get();
        }
        if (cached != null) {
            try {
                return json.readValue(cached, MenuDto.class);
            } catch (JacksonException e) {
                // Overwritten below with a fresh copy.
                log.warn("Menu cache entry of company {} is unreadable, rebuilding: {}", companyId, e.getMessage());
            }
        }
        MenuDto menu = builder.get();
        try {
            redis.opsForValue().set(key, json.writeValueAsString(menu), ttl);
        } catch (DataAccessException e) {
            log.warn("Menu cache write failed for company {}: {}", companyId, e.getMessage());
        }
        return menu;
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
