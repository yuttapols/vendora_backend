package com.vendora.catalog.service;

import com.vendora.catalog.CatalogLimits;
import com.vendora.catalog.dto.MenuDto;
import com.vendora.common.config.VendoraProperties;
import com.vendora.common.persistence.AfterCommit;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

// Storefront menu cache (design §5 as changed by fix-plan-B §4.3):
//   c:{cid}:menu:ver       version, TTL 24 h, bumped after every catalog commit
//   c:{cid}:menu:{locale}  "{ver}:{json}", TTL 10 min, a hit only when {ver} is the current version
// So one shop holds at most 3 keys. cid comes from the resolved slug and locale is only th or en, so one shop can
// never fill another shop's key. A builder that read the old rows cannot overwrite a newer menu: the write is
// conditional on the version it started with.
@Component
public class MenuCache {

    private static final Logger log = LoggerFactory.getLogger(MenuCache.class);
    static final Duration VERSION_TTL = Duration.ofHours(24);

    // A missing version (expired or evicted) restarts from the current time, which is above any earlier value,
    // so a menu cached under an old version can never match again (security-B L1). INCR and EXPIRE in one step.
    private static final RedisScript<Long> BUMP = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 1 then
              redis.call('INCR', KEYS[1])
            else
              redis.call('SET', KEYS[1], ARGV[1])
            end
            redis.call('EXPIRE', KEYS[1], ARGV[2])
            redis.call('DEL', KEYS[2], KEYS[3])
            return 1
            """, Long.class);

    private static final RedisScript<Long> START = new DefaultRedisScript<>("""
            redis.call('SET', KEYS[1], ARGV[1], 'NX', 'EX', ARGV[2])
            return tonumber(redis.call('GET', KEYS[1]))
            """, Long.class);

    private static final RedisScript<Long> WRITE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
              redis.call('SET', KEYS[2], ARGV[2], 'PX', ARGV[3])
              return 1
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final Duration ttl;
    private final int maxBytes;
    private final Clock clock = Clock.systemUTC();
    // One build per (shop, locale, version) in this process; the others wait for it (fix-plan-B §4.4).
    private final ConcurrentHashMap<String, CompletableFuture<MenuDto>> building = new ConcurrentHashMap<>();

    @Autowired
    public MenuCache(StringRedisTemplate redis, JsonMapper json, VendoraProperties props) {
        this(redis, json, props.cache().menuTtl(), CatalogLimits.MENU_MAX_CACHE_BYTES);
    }

    // maxBytes is a constructor argument so a test can use a small one.
    public MenuCache(StringRedisTemplate redis, JsonMapper json, Duration ttl, int maxBytes) {
        this.redis = redis;
        this.json = json;
        this.ttl = ttl;
        this.maxBytes = maxBytes;
    }

    // Must be called inside the transaction that changes the catalog.
    public void invalidateAfterCommit(long companyId) {
        AfterCommit.run(() -> bump(companyId));
    }

    public MenuDto get(long companyId, String locale, Supplier<MenuDto> builder) {
        String menuKey = menuKey(companyId, locale);
        String version;
        try {
            List<String> values = redis.opsForValue().multiGet(List.of(versionKey(companyId), menuKey));
            version = values == null ? null : values.get(0);
            if (version == null) {
                version = start(companyId);
            } else {
                MenuDto hit = parse(companyId, version, values.get(1));
                if (hit != null) {
                    return hit;
                }
            }
        } catch (DataAccessException e) {
            log.warn("Menu cache read failed for company {}, using DB: {}", companyId, e.getMessage());
            return once(companyId + ":" + locale + ":offline", builder);
        }
        String startedWith = version;
        return once(companyId + ":" + locale + ":" + version, () -> {
            // Another build of this version may have just finished and written the cache.
            MenuDto fresh = readAgain(companyId, startedWith, menuKey);
            if (fresh != null) {
                return fresh;
            }
            MenuDto menu = builder.get();
            write(companyId, startedWith, menuKey, menu);
            return menu;
        });
    }

    static String versionKey(long companyId) {
        return "c:" + companyId + ":menu:ver";
    }

    static String menuKey(long companyId, String locale) {
        return "c:" + companyId + ":menu:" + locale;
    }

    private MenuDto once(String key, Supplier<MenuDto> work) {
        CompletableFuture<MenuDto> mine = new CompletableFuture<>();
        CompletableFuture<MenuDto> running = building.putIfAbsent(key, mine);
        if (running != null) {
            try {
                return running.join();
            } catch (CompletionException e) {
                throw e.getCause() instanceof RuntimeException r ? r : e;
            }
        }
        try {
            MenuDto menu = work.get();
            mine.complete(menu);
            return menu;
        } catch (RuntimeException e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            building.remove(key, mine);
        }
    }

    private String start(long companyId) {
        Long version = redis.execute(
                START,
                List.of(versionKey(companyId)),
                String.valueOf(clock.millis()),
                String.valueOf(VERSION_TTL.toSeconds()));
        return String.valueOf(version);
    }

    private MenuDto readAgain(long companyId, String version, String menuKey) {
        try {
            return parse(companyId, version, redis.opsForValue().get(menuKey));
        } catch (DataAccessException e) {
            return null;
        }
    }

    private MenuDto parse(long companyId, String version, String cached) {
        if (cached == null || !cached.startsWith(version + ":")) {
            return null;
        }
        try {
            return json.readValue(cached.substring(version.length() + 1), MenuDto.class);
        } catch (JacksonException e) {
            // Overwritten by the build that follows.
            log.warn("Menu cache entry of company {} is unreadable, rebuilding: {}", companyId, e.getMessage());
            return null;
        }
    }

    private void write(long companyId, String version, String menuKey, MenuDto menu) {
        String body = json.writeValueAsString(menu);
        int bytes = body.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > maxBytes) {
            log.error("Menu of company {} is {} bytes, over cache limit {}; not cached", companyId, bytes, maxBytes);
            return;
        }
        try {
            redis.execute(
                    WRITE,
                    List.of(versionKey(companyId), menuKey),
                    version,
                    version + ":" + body,
                    String.valueOf(ttl.toMillis()));
        } catch (DataAccessException e) {
            log.warn("Menu cache write failed for company {}: {}", companyId, e.getMessage());
        }
    }

    private void bump(long companyId) {
        List<String> keys = Arrays.asList(versionKey(companyId), menuKey(companyId, "th"), menuKey(companyId, "en"));
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                redis.execute(BUMP, keys, String.valueOf(clock.millis()), String.valueOf(VERSION_TTL.toSeconds()));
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
