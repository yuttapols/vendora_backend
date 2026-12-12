package com.vendora.image.job;

import com.vendora.image.service.OrphanImageCleaner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class OrphanImageJob {

    private static final Logger log = LoggerFactory.getLogger(OrphanImageJob.class);
    private static final int BATCH = 20;

    private final OrphanImageCleaner cleaner;

    public OrphanImageJob(OrphanImageCleaner cleaner) {
        this.cleaner = cleaner;
    }

    @Scheduled(
            fixedDelayString = "${vendora.images.orphan-retry-interval}",
            initialDelayString = "${vendora.images.orphan-retry-interval}")
    public void run() {
        try {
            cleaner.runDue(BATCH);
        } catch (RuntimeException e) {
            log.error("Orphan image cleanup failed", e);
        }
    }
}
