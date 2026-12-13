package com.vendora.common.realtime;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.ServiceUnavailableException;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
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

// Open event streams of this process, by bill (design ITER3 §7). One API instance, so no Redis pub/sub.
// Its lifecycle phase is the default one, which stops before the web server's graceful shutdown: an open stream
// would otherwise hold every deploy for the full shutdown timeout.
@Component
public class SseHub implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(SseHub.class);

    private static final int MAX_STREAMS = 500;
    private static final int MAX_PER_BILL = 20;
    // Every customer on the shop's Wi-Fi shares one address.
    private static final int MAX_PER_IP = 100;
    private static final long RETRY_AFTER_SECONDS = 30;
    private static final long STREAM_TIMEOUT_MS = Duration.ofMinutes(30).toMillis();
    private static final String READY = "ready";

    private record BillKey(long companyId, long billId) {}

    // Guarded by this; never held while writing to a client.
    private final Map<BillKey, Set<Stream>> byBill = new HashMap<>();
    private final Map<String, Integer> byIp = new HashMap<>();
    private int total;

    private final ExecutorService writers = Executors.newVirtualThreadPerTaskExecutor();
    private volatile boolean running;
    private volatile boolean stopped;

    // Both ids must come from the database, after the token check. Call it without a transaction: the stream lives
    // for minutes and must not keep a connection.
    public SseEmitter open(long companyId, long billId, String ip) {
        Stream stream = new Stream(new BillKey(companyId, billId), ip);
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

    @EventListener
    void on(BillEvent event) {
        for (Stream stream : streamsOf(new BillKey(event.companyId(), event.billId()))) {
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
        Set<Stream> ofBill = byBill.get(stream.key);
        int onIp = byIp.getOrDefault(stream.ip, 0);
        if (total >= MAX_STREAMS || onIp >= MAX_PER_IP || (ofBill != null && ofBill.size() >= MAX_PER_BILL)) {
            log.warn("Event stream refused: {} open, {} on this address", total, onIp);
            throw new BusinessException(ErrorCode.RATE_LIMITED, Map.of("retryAfterSeconds", RETRY_AFTER_SECONDS));
        }
        byBill.computeIfAbsent(stream.key, k -> new HashSet<>()).add(stream);
        byIp.merge(stream.ip, 1, Integer::sum);
        total++;
    }

    // Safe to call more than once for the same stream.
    private synchronized void remove(Stream stream) {
        Set<Stream> ofBill = byBill.get(stream.key);
        if (ofBill == null || !ofBill.remove(stream)) {
            return;
        }
        if (ofBill.isEmpty()) {
            byBill.remove(stream.key);
        }
        byIp.computeIfPresent(stream.ip, (ip, n) -> n == 1 ? null : n - 1);
        total--;
    }

    private synchronized List<Stream> streamsOf(BillKey key) {
        return List.copyOf(byBill.getOrDefault(key, Set.of()));
    }

    private synchronized List<Stream> all() {
        List<Stream> streams = new ArrayList<>(total);
        byBill.values().forEach(streams::addAll);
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

    // Writes one event at a time. While a write is going on, only the fact that something changed is kept, so a
    // slow client never builds up a queue.
    private final class Stream {

        private final BillKey key;
        private final String ip;
        private final SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MS);

        private boolean writing;
        private String pending;

        Stream(BillKey key, String ip) {
            this.key = key;
            this.ip = ip;
        }

        // type null = heartbeat, pointless while another write is going on.
        void signal(String type) {
            synchronized (this) {
                if (writing) {
                    if (type != null) {
                        pending = type;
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
                    if (pending == null) {
                        writing = false;
                        return;
                    }
                    type = pending;
                    pending = null;
                }
            }
        }
    }
}
