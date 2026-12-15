package com.vendora.common.realtime;

import com.vendora.common.config.VendoraProperties;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.ServiceUnavailableException;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

// Open event streams of this process, by bill (design ITER3 §7) and by shop for the back office (design ITER4 §4).
// One API instance, so no Redis pub/sub.
// Its lifecycle phase is the default one, which stops before the web server's graceful shutdown: an open stream
// would otherwise hold every deploy for the full shutdown timeout.
@Component
public class SseHub implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(SseHub.class);

    // Separate caps, so customers with a bill token cannot take the slots of the back office (security review I4-S
    // L2). Together 500.
    private static final int MAX_BILL_STREAMS = 350;
    private static final int MAX_SHOP_STREAMS = 150;
    // Per bill and per shop: tablets and tabs of one shop, or phones at one table.
    private static final int MAX_PER_KEY = 20;
    // Every customer on the shop's Wi-Fi shares one address.
    private static final int MAX_PER_IP = 100;
    private static final long RETRY_AFTER_SECONDS = 30;
    private static final long BILL_STREAM_TIMEOUT_MS = Duration.ofMinutes(30).toMillis();
    // A timeout of 0 would mean none at all.
    private static final long MIN_SHOP_STREAM_TIMEOUT_MS = 1_000;
    private static final String READY = "ready";

    private sealed interface Key permits BillKey, ShopKey {}

    private record BillKey(long companyId, long billId) implements Key {}

    // Every event of the shop, whatever the bill.
    private record ShopKey(long companyId) implements Key {}

    // Guarded by this; never held while writing to a client.
    private final Map<Key, Set<Stream>> byKey = new HashMap<>();
    private final Map<String, Integer> byIp = new HashMap<>();
    private int total;
    private int shopStreams;

    private final ExecutorService writers = Executors.newVirtualThreadPerTaskExecutor();
    // A back office stream ends when the token that opened it expires, never later than the access token's
    // lifetime, so a disabled employee or a suspended shop is gone as soon as the token is (security review I4-S
    // L3); the client reconnects with its current token.
    private final long maxShopStreamTimeoutMs;
    private final Clock clock;
    private volatile boolean running;
    private volatile boolean stopped;

    public SseHub(VendoraProperties props, Clock clock) {
        this.maxShopStreamTimeoutMs = props.security().jwt().accessTtl().toMillis();
        this.clock = clock;
    }

    // Both ids must come from the database, after the token check. Call it without a transaction: the stream lives
    // for minutes and must not keep a connection.
    public SseEmitter open(long companyId, long billId, String ip) {
        return open(new Stream(new BillKey(companyId, billId), ip, BILL_STREAM_TIMEOUT_MS));
    }

    // companyId must come from TenantContext (the staff token), never from the request. tokenExpiresAt is the exp
    // of that token (null = unknown: the access token's lifetime). Same rules as open().
    public SseEmitter openShop(long companyId, String ip, Instant tokenExpiresAt) {
        return open(new Stream(new ShopKey(companyId), ip, shopStreamTimeoutMs(tokenExpiresAt)));
    }

    private long shopStreamTimeoutMs(Instant tokenExpiresAt) {
        if (tokenExpiresAt == null) {
            return maxShopStreamTimeoutMs;
        }
        long left = Duration.between(clock.instant(), tokenExpiresAt).toMillis();
        return Math.max(MIN_SHOP_STREAM_TIMEOUT_MS, Math.min(maxShopStreamTimeoutMs, left));
    }

    private SseEmitter open(Stream stream) {
        register(stream);
        stream.emitter.onCompletion(() -> remove(stream));
        stream.emitter.onError(e -> remove(stream));
        stream.emitter.onTimeout(() -> {
            remove(stream);
            stream.emitter.complete();
        });
        stream.signal(READY);
        return stream.emitter;
    }

    // Published after commit by BillEvents, so a stream never hears of a change that was rolled back. Only the
    // streams of the event's own bill and own shop get it.
    @EventListener
    void on(BillEvent event) {
        for (Stream stream :
                streamsOf(new BillKey(event.companyId(), event.billId()), new ShopKey(event.companyId()))) {
            stream.signal(event.type().wireName());
        }
    }

    // Keeps proxies from closing a quiet stream, and finds clients that are gone.
    @Scheduled(fixedDelay = 20_000, initialDelay = 20_000)
    void heartbeat() {
        for (Stream stream : all()) {
            stream.signal(null);
        }
    }

    private synchronized void register(Stream stream) {
        if (stopped) {
            throw new ServiceUnavailableException("Event streams are shutting down", null);
        }
        Set<Stream> ofKey = byKey.get(stream.key);
        int onKey = ofKey == null ? 0 : ofKey.size();
        int onIp = byIp.getOrDefault(stream.ip, 0);
        boolean shop = stream.key instanceof ShopKey;
        boolean full = shop ? shopStreams >= MAX_SHOP_STREAMS : total - shopStreams >= MAX_BILL_STREAMS;
        if (full || onIp >= MAX_PER_IP || onKey >= MAX_PER_KEY) {
            // Counts only: no ids, names or addresses in the log.
            log.warn(
                    "Event stream refused: {} open ({} shop, {} bill), {} on this address, {} on this {}",
                    total,
                    shopStreams,
                    total - shopStreams,
                    onIp,
                    onKey,
                    shop ? "shop" : "bill");
            throw new BusinessException(ErrorCode.RATE_LIMITED, Map.of("retryAfterSeconds", RETRY_AFTER_SECONDS));
        }
        byKey.computeIfAbsent(stream.key, k -> new HashSet<>()).add(stream);
        byIp.merge(stream.ip, 1, Integer::sum);
        total++;
        if (shop) {
            shopStreams++;
        }
    }

    // Safe to call more than once for the same stream.
    private synchronized void remove(Stream stream) {
        Set<Stream> ofKey = byKey.get(stream.key);
        if (ofKey == null || !ofKey.remove(stream)) {
            return;
        }
        if (ofKey.isEmpty()) {
            byKey.remove(stream.key);
        }
        byIp.computeIfPresent(stream.ip, (ip, n) -> n == 1 ? null : n - 1);
        total--;
        if (stream.key instanceof ShopKey) {
            shopStreams--;
        }
    }

    private synchronized List<Stream> streamsOf(Key... keys) {
        List<Stream> streams = new ArrayList<>();
        for (Key key : keys) {
            streams.addAll(byKey.getOrDefault(key, Set.of()));
        }
        return streams;
    }

    private synchronized List<Stream> all() {
        List<Stream> streams = new ArrayList<>(total);
        byKey.values().forEach(streams::addAll);
        return streams;
    }

    @Override
    public void start() {
        stopped = false;
        running = true;
    }

    @Override
    public void stop() {
        List<Stream> open;
        synchronized (this) {
            stopped = true;
            open = all();
        }
        // On other threads: complete() waits for a write that is still going to a slow client.
        open.forEach(s -> writers.execute(s.emitter::complete));
        running = false;
        log.info("Closed {} event streams", open.size());
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @PreDestroy
    void close() {
        writers.shutdown();
    }

    // Writes one event at a time. While a write is going on, each event type is kept once (at most one per
    // BillEvent.Type), so a slow client never builds up a queue, and the back office still hears an order.placed that
    // arrived together with a payment.submitted (they make different sounds, design ITER4 §4.3).
    private final class Stream {

        private final Key key;
        private final String ip;
        private final SseEmitter emitter;

        private boolean writing;
        private final Set<String> pending = new LinkedHashSet<>();

        Stream(Key key, String ip, long timeoutMs) {
            this.key = key;
            this.ip = ip;
            this.emitter = new SseEmitter(timeoutMs);
        }

        // type null = heartbeat, pointless while another write is going on.
        void signal(String type) {
            synchronized (this) {
                if (writing) {
                    if (type != null) {
                        pending.add(type);
                    }
                    return;
                }
                writing = true;
            }
            writers.execute(() -> write(type));
        }

        private void write(String first) {
            String type = first;
            while (true) {
                try {
                    emitter.send(
                            type == null
                                    ? SseEmitter.event().comment("hb")
                                    : SseEmitter.event().data("{\"type\":\"" + type + "\"}"));
                } catch (IOException | RuntimeException e) {
                    // The client is gone; the container closes the request by itself. "writing" stays true, so
                    // nothing is sent to it again.
                    remove(this);
                    return;
                }
                synchronized (this) {
                    if (pending.isEmpty()) {
                        writing = false;
                        return;
                    }
                    var next = pending.iterator();
                    type = next.next();
                    next.remove();
                }
            }
        }
    }
}
