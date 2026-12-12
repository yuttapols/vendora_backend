package com.vendora.image.job;

import com.vendora.common.config.VendoraProperties;
import com.vendora.image.storage.ImageStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// Daily proof that no slip is public: both counts must be 0.
@Component
public class ImagePrivacyAuditJob {

    private static final Logger log = LoggerFactory.getLogger(ImagePrivacyAuditJob.class);

    public record Result(long authenticatedUnderPublic, long uploadUnderPrivate) {}

    private final ImageStorage storage;
    private final String env;

    public ImagePrivacyAuditJob(ImageStorage storage, VendoraProperties props) {
        this.storage = storage;
        this.env = props.images().env();
    }

    @Scheduled(cron = "${vendora.images.privacy-audit-cron}", zone = "Asia/Bangkok")
    public void run() {
        try {
            audit();
        } catch (RuntimeException e) {
            log.error("Image privacy audit could not run: {}", e.getMessage());
        }
    }

    // null when storage is not configured.
    public Result audit() {
        if (!storage.configured()) {
            return null;
        }
        Result result = new Result(storage.countMisplaced(env, true), storage.countMisplaced(env, false));
        if (result.authenticatedUnderPublic() > 0 || result.uploadUnderPrivate() > 0) {
            log.error("ALERT image privacy audit: {}", result);
        } else {
            log.info("Image privacy audit OK");
        }
        return result;
    }
}
