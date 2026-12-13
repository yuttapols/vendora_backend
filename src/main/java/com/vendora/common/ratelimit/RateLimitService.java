package com.vendora.common.ratelimit;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.ServiceUnavailableException;
import io.github.bucket4j.Bucket;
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
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.stereotype.Service;

// Redis down: normal rules are counted in memory with the same limits (one API instance, so just as exact);
// login rules answer 503 (design ITER3 §9 L2).
@Service
public class RateLimitService implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(RateLimitService.class);
    private static final Duration REQUEST_TIMEOUT = Duration.ofMillis(500);
    private static final long RETRY_AFTER_FAILURE_NANOS = Duration.ofSeconds(5).toNanos();
    private static final int MAX_LOCAL_BUCKETS = 10_000;

    private final LettuceConnectionFactory connectionFactory;
    private final Clock clock;
    private final Map<RateLimitRule, BucketConfiguration> configurations = new EnumMap<>(RateLimitRule.class);

    // Least recently used keys go first, so many addresses cannot fill the memory.
    private final Map<String, Bucket> local = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bucket> eldest) {
            return size() > MAX_LOCAL_BUCKETS;
        }
    };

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
        long waitNanos = take(rule, key);
        if (waitNanos > 0) {
            long seconds = Math.max(1, Math.ceilDiv(waitNanos, 1_000_000_000L));
            log.warn("Rate limit {} exceeded, retry after {}s", rule, seconds);
            throw new BusinessException(ErrorCode.RATE_LIMITED, Map.of("retryAfterSeconds", seconds));
        }
    }

    // For side effects that are skipped, not refused, when over the limit (e.g. the order email).
    public boolean tryConsume(RateLimitRule rule, String key) {
        return take(rule, key) == 0;
    }

    // 0 when a token was taken, otherwise the time until the next one.
    private long take(RateLimitRule rule, String key) {
        String bucketKey = "rl:" + rule.name() + ":" + key;
        if (System.nanoTime() - skipUntilNanos < 0) {
            return takeLocally(rule, bucketKey, null);
        }
        try {
            return waitNanos(buckets()
                    .getProxy(bucketKey, () -> configurations.get(rule))
                    .tryConsumeAndReturnRemaining(1));
        } catch (RuntimeException e) {
            skipUntilNanos = System.nanoTime() + RETRY_AFTER_FAILURE_NANOS;
            closeConnection();
            log.error("Rate limiter unavailable, counting in memory, retry in 5s: {}", e.toString());
            return takeLocally(rule, bucketKey, e);
        }
    }

    private long takeLocally(RateLimitRule rule, String bucketKey, RuntimeException cause) {
        if (rule.failClosed()) {
            throw new ServiceUnavailableException("Rate limiter unavailable for " + rule, cause);
        }
        Bucket bucket;
        synchronized (local) {
            bucket = local.computeIfAbsent(bucketKey, k -> localBucket(rule));
        }
        return waitNanos(bucket.tryConsumeAndReturnRemaining(1));
    }

    private Bucket localBucket(RateLimitRule rule) {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(rule.limit()).refillIntervally(rule.limit(), rule.window()))
                .withCustomTimePrecision(wallClock())
                .build();
    }

    private static long waitNanos(ConsumptionProbe probe) {
        return probe.isConsumed() ? 0 : Math.max(1, probe.getNanosToWaitForRefill());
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
