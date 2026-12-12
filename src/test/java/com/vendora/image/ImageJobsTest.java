package com.vendora.image;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.image.job.ImagePrivacyAuditJob;
import com.vendora.image.job.OrphanImageJob;
import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.FakeImageStorage.Destroyed;
import com.vendora.support.TestDataFactory;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ImageJobsTest extends AbstractIntegrationTest {

    @Autowired
    OrphanImageJob orphanJob;

    @Autowired
    ImagePrivacyAuditJob auditJob;

    long shop;

    @BeforeEach
    void shop() {
        shop = TestDataFactory.company(jdbc, "orphan-shop", "RETAIL_QUEUE");
    }

    @Test
    void dueOrphan_isDestroyedAndRemoved() {
        orphan("due1", clock.instant().minusSeconds(1));
        orphan("later", clock.instant().plus(Duration.ofHours(1)));

        orphanJob.run();

        assertThat(images.destroyed).containsExactly(new Destroyed("due1", "upload"));
        assertThat(jdbc.sql("SELECT public_id FROM orphan_images")
                        .query(String.class)
                        .list())
                .containsExactly("later");
    }

    @Test
    void failedDestroy_backsOffAndKeepsTheRow() {
        orphan("stuck", clock.instant().minusSeconds(1));
        images.failDestroy = true;

        orphanJob.run();

        Map<String, Object> row =
                jdbc.sql("SELECT * FROM orphan_images").query().singleRow();
        assertThat(row).containsEntry("attempts", 1);
        assertThat(row.get("last_error")).isNotNull();
        assertThat(((java.sql.Timestamp) row.get("next_attempt_at")).toInstant())
                .isAfter(clock.instant());
    }

    @Test
    void storageNotConfigured_leavesOrphansAlone() {
        orphan("waiting", clock.instant().minusSeconds(1));
        images.configured = false;

        orphanJob.run();

        assertThat(jdbc.sql("SELECT attempts FROM orphan_images")
                        .query(Integer.class)
                        .single())
                .isZero();
    }

    @Test
    void privacyAudit_reportsMisplacedAssets() {
        assertThat(auditJob.audit()).isEqualTo(new ImagePrivacyAuditJob.Result(0, 0));
        images.misplacedPublic = 2;
        images.misplacedPrivate = 1;
        assertThat(auditJob.audit()).isEqualTo(new ImagePrivacyAuditJob.Result(2, 1));
        images.configured = false;
        assertThat(auditJob.audit()).isNull();
    }

    private void orphan(String publicId, java.time.Instant due) {
        jdbc.sql("""
                        INSERT INTO orphan_images (company_id, public_id, type, next_attempt_at)
                        VALUES (:cid, :pid, 'upload', :due)
                        """)
                .param("cid", shop)
                .param("pid", publicId)
                .param("due", due.atOffset(ZoneOffset.UTC))
                .update();
    }
}
