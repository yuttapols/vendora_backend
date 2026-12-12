package com.vendora.common.retention;

import com.vendora.common.config.VendoraProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.function.IntSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// Doc 06 §4.3. audit_logs need an export first, and financial data is never deleted.
@Component
public class RetentionJob {

    private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);

    private final RetentionRepository rows;
    private final VendoraProperties.Retention config;
    private final Clock clock;

    RetentionJob(RetentionRepository rows, VendoraProperties props, Clock clock) {
        this.rows = rows;
        this.config = props.retention();
        this.clock = clock;
    }

    @Scheduled(cron = "${vendora.retention.cron}", zone = "Asia/Bangkok")
    public void run() {
        Instant now = clock.instant();
        int batch = config.batchSize();
        clean("refresh_tokens", () -> rows.deleteRefreshTokens(now.minus(config.refreshTokens()), batch));
        clean("action_tokens", () -> rows.deleteActionTokens(now.minus(config.actionTokens()), batch));
        clean("notification_outbox", () -> rows.deleteSentMails(now.minus(config.sentMails()), batch));
    }

    private void clean(String table, IntSupplier deleteBatch) {
        int total = 0;
        try {
            int deleted;
            do {
                deleted = deleteBatch.getAsInt();
                total += deleted;
            } while (deleted == config.batchSize());
            log.info("Retention: {} rows deleted from {}", total, table);
        } catch (RuntimeException e) {
            log.error("Retention: {} failed after {} rows, retrying at the next run", table, total, e);
        }
    }
}
