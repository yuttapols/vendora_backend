package com.vendora.image.service;

import com.vendora.image.repository.OrphanImageRepository;
import com.vendora.image.repository.OrphanImageRepository.Orphan;
import com.vendora.image.storage.ImageStorage;
import com.vendora.image.storage.ImageStorageException;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

// Deletes files nothing points at. The row is written first, so a crash never loses track of a file.
@Component
public class OrphanImageCleaner {

    private static final Logger log = LoggerFactory.getLogger(OrphanImageCleaner.class);
    private static final Duration LEASE = Duration.ofMinutes(5);
    private static final Duration MAX_BACKOFF = Duration.ofHours(6);
    private static final int ALERT_AFTER = 5;

    private final OrphanImageRepository orphans;
    private final ImageStorage storage;
    private final Clock clock;

    public OrphanImageCleaner(OrphanImageRepository orphans, ImageStorage storage, Clock clock) {
        this.orphans = orphans;
        this.storage = storage;
        this.clock = clock;
    }

    Orphan register(long companyId, String publicId, String type) {
        return orphans.insert(companyId, publicId, type, clock.instant().plus(LEASE));
    }

    void destroy(Orphan orphan) {
        try {
            storage.destroy(orphan.publicId(), orphan.type());
        } catch (ImageStorageException e) {
            int attempts = orphan.attempts() + 1;
            if (attempts >= ALERT_AFTER) {
                log.error(
                        "Image {} still not deleted after {} attempts: {}",
                        orphan.publicId(),
                        attempts,
                        e.getMessage());
            } else {
                log.warn("Image {} not deleted, will retry: {}", orphan.publicId(), e.getMessage());
            }
            orphans.markFailed(orphan.id(), e.getMessage(), clock.instant().plus(backoff(attempts)));
            return;
        }
        orphans.delete(orphan.id());
    }

    public void runDue(int limit) {
        if (storage.configured()) {
            orphans.claimDue(clock.instant(), LEASE, limit).forEach(this::destroy);
        }
    }

    private static Duration backoff(int attempts) {
        Duration wait = Duration.ofMinutes(1L << Math.min(attempts, 10));
        return wait.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : wait;
    }
}
