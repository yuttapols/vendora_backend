package com.vendora.common.tenant;

import com.vendora.common.config.VendoraProperties;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.company.entity.CompanyStatus;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class CompanyStatusCache {

    private static final Logger log = LoggerFactory.getLogger(CompanyStatusCache.class);

    private final StringRedisTemplate redis;
    private final JdbcClient jdbc;
    private final Duration ttl;

    public CompanyStatusCache(StringRedisTemplate redis, JdbcClient jdbc, VendoraProperties props) {
        this.redis = redis;
        this.jdbc = jdbc;
        this.ttl = props.cache().companyStatusTtl();
    }

    public CompanyStatus status(long companyId) {
        String key = key(companyId);
        try {
            String cached = redis.opsForValue().get(key);
            if (cached != null) {
                return CompanyStatus.valueOf(cached);
            }
        } catch (DataAccessException e) {
            log.warn("Redis read failed for {}, using DB: {}", key, e.getMessage());
            return load(companyId);
        }
        CompanyStatus status = load(companyId);
        try {
            redis.opsForValue().set(key, status.name(), ttl);
        } catch (DataAccessException e) {
            log.warn("Redis write failed for {}: {}", key, e.getMessage());
        }
        return status;
    }

    public void evict(long companyId) {
        try {
            redis.delete(key(companyId));
        } catch (DataAccessException e) {
            log.warn("Redis evict failed for company {}; status refreshes within TTL", companyId);
        }
    }

    private CompanyStatus load(long companyId) {
        return jdbc.sql("SELECT status FROM companies WHERE id = :id")
                .param("id", companyId)
                .query(String.class)
                .optional()
                .map(CompanyStatus::valueOf)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private static String key(long companyId) {
        return "c:" + companyId + ":status";
    }
}
