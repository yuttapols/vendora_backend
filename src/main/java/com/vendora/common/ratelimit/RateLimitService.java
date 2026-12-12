package com.vendora.common.ratelimit;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.ServiceUnavailableException;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.TimeMeter;
import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.redis.lettuce.Bucket4jLettuce;
import io.lettuce.core.RedisClient;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.stereotype.Service;

// Redis down: normal rules let requests pass, login rules answer 503.
@Service
public class RateLimitService implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(RateLimitService.class);
    private static final Duration REQUEST_TIMEOUT = Duration.ofMillis(500);
    private static final long RETRY_AFTER_FAILURE_NANOS = Duration.ofSeconds(5).toNanos();

    private final LettuceConnectionFactory connectionFactory;
    private final Clock clock;
    private final Map<RateLimitRule, BucketConfiguration> configurations = new EnumMap<>(RateLimitRule.class);

    private StatefulRedisConnection<String, byte[]> connection;
    private RedisClient client;
    private ProxyManager<String> buckets;
    private volatile long skipUntilNanos = System.nanoTime();

    public RateLimitService(LettuceConnectionFactory connectionFactory, Clock clock) {
        this.connectionFactory = connectionFactory;
        this.clock = clock;
        for (RateLimitRule rule : RateLimitRule.values()) {
            configurations.put(
                    rule,
                    BucketConfiguration.builder()
                            .addLimit(
                                    limit -> limit.capacity(rule.limit()).refillIntervally(rule.limit(), rule.window()))
                            .build());
        }
    }

    public void consume(RateLimitRule rule, String key) {
        if (System.nanoTime() - skipUntilNanos < 0) {
            onUnavailable(rule, null);
            return;
        }
        ConsumptionProbe probe;
        try {
            probe = buckets()
                    .getProxy("rl:" + rule.name() + ":" + key, () -> configurations.get(rule))
                    .tryConsumeAndReturnRemaining(1);
        } catch (RuntimeException e) {
            skipUntilNanos = System.nanoTime() + RETRY_AFTER_FAILURE_NANOS;
            closeConnection();
            log.error("Rate limiter unavailable, retry in 5s: {}", e.toString());
            onUnavailable(rule, e);
            return;
        }
        if (!probe.isConsumed()) {
            long seconds = Math.max(1, Math.ceilDiv(probe.getNanosToWaitForRefill(), 1_000_000_000L));
            log.warn("Rate limit {} exceeded, retry after {}s", rule, seconds);
            throw new BusinessException(ErrorCode.RATE_LIMITED, Map.of("retryAfterSeconds", seconds));
        }
    }

    private static void onUnavailable(RateLimitRule rule, RuntimeException cause) {
        if (rule.failClosed()) {
            throw new ServiceUnavailableException("Rate limiter unavailable for " + rule, cause);
        }
    }

    // The factory creates a new client when it is restarted; a connection of the old client is dead for good.
    private synchronized ProxyManager<String> buckets() {
        RedisClient current = (RedisClient) connectionFactory.getRequiredNativeClient();
        if (buckets == null || client != current) {
            closeConnection();
            connection = current.connect(RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE));
            client = current;
            buckets = Bucket4jLettuce.casBasedBuilder(connection)
                    .clientClock(wallClock())
                    .requestTimeout(REQUEST_TIMEOUT)
                    .expirationAfterWrite(
                            ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(Duration.ofSeconds(10)))
                    .build();
        }
        return buckets;
    }

    private synchronized void closeConnection() {
        buckets = null;
        if (connection != null) {
            connection.closeAsync();
            connection = null;
        }
    }

    private TimeMeter wallClock() {
        return new TimeMeter() {
            @Override
            public long currentTimeNanos() {
                Instant now = clock.instant();
                return now.getEpochSecond() * 1_000_000_000L + now.getNano();
            }

            @Override
            public boolean isWallClockBased() {
                return true;
            }
        };
    }

    @Override
    @PreDestroy
    public void close() {
        closeConnection();
    }
}
