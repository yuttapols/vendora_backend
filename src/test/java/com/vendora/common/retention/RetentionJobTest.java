package com.vendora.common.retention;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vendora.auth.service.RefreshTokenService;
import com.vendora.common.config.VendoraProperties;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.PrincipalType;
import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.AuthHelper;
import com.vendora.support.TestDataFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.scheduling.Trigger;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.support.SimpleTriggerContext;
import org.springframework.security.authentication.BadCredentialsException;

@ExtendWith(OutputCaptureExtension.class)
class RetentionJobTest extends AbstractIntegrationTest {

    @Autowired
    RetentionJob job;

    @Autowired
    VendoraProperties props;

    @Autowired
    RefreshTokenService refreshTokens;

    @Autowired
    AuthHelper auth;

    @Autowired
    List<ScheduledTaskHolder> scheduled;

    @Test
    void refreshTokens_expiredOrRevokedOver30Days_areDeleted() {
        refreshToken("expired-30d", ago(30, 0), null);
        refreshToken("expired-over-30d", ago(30, 1), null);
        refreshToken("revoked-30d", ahead(1), ago(30, 0));
        refreshToken("revoked-over-30d", ahead(1), ago(30, 1));
        refreshToken("active", ahead(1), null);

        job.run();

        assertThat(hashes("refresh_tokens")).containsExactly("expired-30d", "revoked-30d", "active");
    }

    @Test
    void actionTokens_expiredOver7Days_areDeleted() {
        actionToken("expired-7d", ago(7, 0), null);
        actionToken("expired-over-7d", ago(7, 1), null);
        actionToken("used-but-not-expired", ahead(1), ago(8, 0));

        job.run();

        assertThat(hashes("action_tokens")).containsExactly("expired-7d", "used-but-not-expired");
    }

    @Test
    void mails_onlySentOver30Days_areDeleted() {
        mail("sent-30d", "SENT", ago(30, 0));
        mail("sent-over-30d", "SENT", ago(30, 1));
        mail("dead", "DEAD", null);
        mail("failed", "FAILED", null);
        mail("pending", "PENDING", null);

        job.run();

        assertThat(recipients()).containsExactly("sent-30d", "dead", "failed", "pending");
    }

    @Test
    void auditLogs_areKept() {
        jdbc.sql("INSERT INTO audit_logs (actor_type, action, created_at) VALUES ('SYSTEM', 'LOGIN_SUCCESS', :at)")
                .param("at", ago(2000, 0).atOffset(ZoneOffset.UTC))
                .update();

        job.run();

        assertThat(count("audit_logs")).isEqualTo(1);
    }

    // Each token points at the next one, so a batch must never remove a token before the one pointing at it.
    @Test
    void rotationChainLongerThanOneBatch_isDeletedInOneRun(CapturedOutput output) {
        int rows = props.retention().batchSize() * 2 + 1;
        jdbc.sql("""
                        INSERT INTO refresh_tokens
                            (principal_type, principal_id, family_id, token_hash, expires_at, revoked_at)
                        SELECT 'STAFF', 1, '00000000-0000-0000-0000-000000000001', 'chain-' || g, :old, :old
                        FROM generate_series(1, :rows) g
                        """)
                .param("old", ago(31, 0).atOffset(ZoneOffset.UTC))
                .param("rows", rows)
                .update();
        jdbc.sql("UPDATE refresh_tokens SET replaced_by_id = id + 1 WHERE id < (SELECT max(id) FROM refresh_tokens)")
                .update();

        job.run();

        assertThat(count("refresh_tokens")).isZero();
        assertThat(output)
                .contains(
                        "Retention: " + rows + " rows deleted from refresh_tokens",
                        "Retention: 0 rows deleted from action_tokens",
                        "Retention: 0 rows deleted from notification_outbox");
    }

    @Test
    void oneTableFailing_doesNotStopTheOthers(CapturedOutput output) {
        refreshToken("old", ago(31, 0), null);
        mail("old", "SENT", ago(31, 0));
        jdbc.sql("ALTER TABLE action_tokens RENAME TO action_tokens_gone").update();
        try {
            job.run();
        } finally {
            jdbc.sql("ALTER TABLE action_tokens_gone RENAME TO action_tokens").update();
        }

        assertThat(hashes("refresh_tokens")).isEmpty();
        assertThat(recipients()).isEmpty();
        assertThat(output).contains("Retention: action_tokens failed after 0 rows");
    }

    @Test
    void replayOfRotatedTokenStillInRange_killsTheSession() {
        String stolen = login();
        String latest = keepRefreshing(stolen);
        clock.advance(Duration.ofDays(9));

        job.run();

        assertThatThrownBy(() -> rotate(stolen))
                .isInstanceOfSatisfying(
                        BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.REFRESH_REUSED));
        assertThatThrownBy(() -> rotate(latest)).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void sessionOlderThan30Days_keepsWorkingAfterItsFirstTokenIsDeleted() {
        String latest = keepRefreshing(login());
        clock.advance(Duration.ofDays(11));

        job.run();

        assertThat(count("refresh_tokens")).isEqualTo(3);
        assertThat(rotate(latest)).isNotBlank();
    }

    @Test
    void job_isScheduledDaily() {
        Trigger trigger = scheduled.stream()
                .flatMap(holder -> holder.getScheduledTasks().stream())
                .filter(task -> task.toString().contains("RetentionJob.run"))
                .map(task -> ((CronTask) task.getTask()).getTrigger())
                .findFirst()
                .orElseThrow();

        // 04:00 in Bangkok is 21:00 UTC of the day before.
        Instant first = nextRun(trigger, Instant.parse("2026-12-14T05:00:00Z"));
        assertThat(first).isEqualTo("2026-12-14T21:00:00Z");
        assertThat(nextRun(trigger, first)).isEqualTo("2026-12-15T21:00:00Z");
    }

    private static Instant nextRun(Trigger trigger, Instant after) {
        return trigger.nextExecution(new SimpleTriggerContext(Clock.fixed(after, ZoneOffset.UTC)));
    }

    private String login() {
        long shop = TestDataFactory.company(jdbc, "shop-a", "RETAIL_QUEUE");
        return refreshTokens.issue(
                auth.staff(TestDataFactory.staff(jdbc, shop, "owner@a.test", "ADMIN_COMPANY")), null, null);
    }

    // Four tokens, 10 days apart: the first is revoked on day 10, the last is created on day 30.
    private String keepRefreshing(String raw) {
        String latest = raw;
        for (int i = 0; i < 3; i++) {
            clock.advance(Duration.ofDays(10));
            latest = rotate(latest);
        }
        return latest;
    }

    private String rotate(String raw) {
        return refreshTokens.rotate(raw, PrincipalType.STAFF, null, null).newRawToken();
    }

    private Instant ago(int days, int seconds) {
        return clock.instant().minus(Duration.ofDays(days)).minusSeconds(seconds);
    }

    private Instant ahead(int days) {
        return clock.instant().plus(Duration.ofDays(days));
    }

    private void refreshToken(String hash, Instant expiresAt, Instant revokedAt) {
        jdbc.sql("""
                        INSERT INTO refresh_tokens
                            (principal_type, principal_id, family_id, token_hash, expires_at, revoked_at)
                        VALUES ('STAFF', 1, gen_random_uuid(), :hash, :expires, CAST(:revoked AS timestamptz))
                        """)
                .param("hash", hash)
                .param("expires", expiresAt.atOffset(ZoneOffset.UTC))
                .param("revoked", revokedAt == null ? null : revokedAt.toString())
                .update();
    }

    private void actionToken(String hash, Instant expiresAt, Instant usedAt) {
        jdbc.sql("""
                        INSERT INTO action_tokens
                            (principal_type, principal_id, purpose, token_hash, expires_at, used_at)
                        VALUES ('STAFF', 1, 'INVITE', :hash, :expires, CAST(:used AS timestamptz))
                        """)
                .param("hash", hash)
                .param("expires", expiresAt.atOffset(ZoneOffset.UTC))
                .param("used", usedAt == null ? null : usedAt.toString())
                .update();
    }

    private void mail(String recipient, String status, Instant sentAt) {
        jdbc.sql("""
                        INSERT INTO notification_outbox
                            (template, recipient, payload, status, next_attempt_at, created_at, sent_at)
                        VALUES ('INVITE', :recipient, '{}', :status, :old, :old, CAST(:sent AS timestamptz))
                        """)
                .param("recipient", recipient)
                .param("status", status)
                .param("old", ago(400, 0).atOffset(ZoneOffset.UTC))
                .param("sent", sentAt == null ? null : sentAt.toString())
                .update();
    }

    private List<String> hashes(String table) {
        return jdbc.sql("SELECT trim(token_hash) FROM " + table + " ORDER BY id")
                .query(String.class)
                .list();
    }

    private List<String> recipients() {
        return jdbc.sql("SELECT recipient FROM notification_outbox ORDER BY id")
                .query(String.class)
                .list();
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }
}
