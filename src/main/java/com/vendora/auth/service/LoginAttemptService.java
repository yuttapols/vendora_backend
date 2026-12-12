package com.vendora.auth.service;

import com.vendora.common.config.VendoraProperties;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.ServiceUnavailableException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

// Redis down -> 503, never an uncounted password guess.
// Hash per key: n = failures, exp = epoch millis when the count (or lock) ends.
@Service
public class LoginAttemptService {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);

    // ARGV: now, window millis, "1" when every failure restarts the window.
    private static final RedisScript<Long> RECORD = new DefaultRedisScript<>("""
            local exp = tonumber(redis.call('HGET', KEYS[1], 'exp') or '0')
            if exp > 0 and exp <= tonumber(ARGV[1]) then redis.call('DEL', KEYS[1]) end
            local n = redis.call('HINCRBY', KEYS[1], 'n', 1)
            if n == 1 or ARGV[3] == '1' then
              redis.call('HSET', KEYS[1], 'exp', string.format('%.0f', tonumber(ARGV[1]) + tonumber(ARGV[2])))
              redis.call('PEXPIRE', KEYS[1], ARGV[2])
            end
            return n
            """, Long.class);

    private final StringRedisTemplate redis;
    private final VendoraProperties.Login limits;
    private final Clock clock;

    public LoginAttemptService(StringRedisTemplate redis, VendoraProperties props, Clock clock) {
        this.redis = redis;
        this.limits = props.security().login();
        this.clock = clock;
    }

    public void checkNotLocked(String emailLower, String ip) {
        check(accountKey(emailLower), limits.maxAttempts());
        check(ipKey(ip), limits.ipMaxAttempts());
    }

    public void recordFailure(String emailLower, String ip) {
        record(accountKey(emailLower), limits.lockDuration(), true, limits.maxAttempts());
        record(ipKey(ip), limits.ipWindow(), false, limits.ipMaxAttempts());
    }

    public void reset(String emailLower) {
        try {
            redis.delete(accountKey(emailLower));
        } catch (DataAccessException e) {
            log.warn("Login attempts not reset, Redis unavailable: {}", e.getMessage());
        }
    }

    private void check(String key, int max) {
        List<Object> values;
        try {
            values = redis.opsForHash().multiGet(key, List.of("n", "exp"));
        } catch (DataAccessException e) {
            throw new ServiceUnavailableException("Cannot check login lock", e);
        }
        if (values.get(0) == null || values.get(1) == null) {
            return;
        }
        long remaining = Long.parseLong(values.get(1).toString()) - clock.millis();
        if (Integer.parseInt(values.get(0).toString()) >= max && remaining > 0) {
            long minutes = Math.ceilDiv(remaining, Duration.ofMinutes(1).toMillis());
            throw new BusinessException(ErrorCode.ACCOUNT_LOCKED, null, minutes);
        }
    }

    private void record(String key, Duration window, boolean sliding, int max) {
        try {
            Long n = redis.execute(
                    RECORD,
                    List.of(key),
                    String.valueOf(clock.millis()),
                    String.valueOf(window.toMillis()),
                    sliding ? "1" : "0");
            if (n != null && n == max) {
                log.warn("Login locked for {} after {} failures", sliding ? "one account" : key, n);
            }
        } catch (DataAccessException e) {
            throw new ServiceUnavailableException("Cannot count login failure", e);
        }
    }

    private static String accountKey(String emailLower) {
        return "la:acct:" + emailLower;
    }

    private static String ipKey(String ip) {
        return "la:ip:" + ip;
    }
}
