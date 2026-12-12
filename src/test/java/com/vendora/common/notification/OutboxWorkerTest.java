package com.vendora.common.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.vendora.support.AbstractIntegrationTest;
import com.vendora.support.CapturingEmailSender;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class OutboxWorkerTest extends AbstractIntegrationTest {

    static final String LINK = "https://vendora.test/admin/verify-email?token=SECRET";

    @Autowired
    OutboxService outbox;

    @Autowired
    OutboxWorker worker;

    @Autowired
    CapturingEmailSender mail;

    @Autowired
    PlatformTransactionManager txManager;

    TransactionTemplate tx;

    @BeforeEach
    void setUp() {
        mail.reset();
        tx = new TransactionTemplate(txManager);
    }

    @Test
    void enqueue_requiresTransaction() {
        assertThatThrownBy(() -> outbox.enqueue(null, EmailTemplate.INVITE, "a@a.test", "th", Map.of("link", LINK)))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void enqueuedInRolledBackTransaction_isNotSent() {
        tx.executeWithoutResult(status -> {
            outbox.enqueue(null, EmailTemplate.INVITE, "a@a.test", "th", Map.of("link", LINK));
            status.setRollbackOnly();
        });
        assertThat(worker.runOnce()).isZero();
        assertThat(mail.sent()).isEmpty();
    }

    @Test
    void runOnce_rendersLocaleTemplateAndMarksSent() {
        enqueue("en@a.test", "en", EmailTemplate.VERIFY_EMAIL);
        enqueue("th@a.test", "th", EmailTemplate.VERIFY_EMAIL);
        assertThat(worker.runOnce()).isEqualTo(2);
        assertThat(mail.sent().get(0).subject()).isEqualTo("Verify your email for your Vendora shop");
        assertThat(mail.sent().get(0).html()).contains(LINK, "Hello");
        assertThat(mail.sent().get(1).subject()).startsWith("ยืนยันอีเมล");
        assertThat(mail.sent().get(1).html()).contains(LINK, "สวัสดี");
        assertThat(statuses()).containsOnly("SENT");
        assertThat(worker.runOnce()).isZero();
    }

    @Test
    void everyTemplate_rendersInBothLanguages() {
        for (EmailTemplate template : EmailTemplate.values()) {
            enqueue("a@a.test", "th", template);
            enqueue("a@a.test", "en", template);
        }
        assertThat(worker.runOnce()).isEqualTo(EmailTemplate.values().length * 2);
        assertThat(mail.sent()).allSatisfy(m -> {
            assertThat(m.html()).contains(LINK).doesNotContain(" th:", "??");
            assertThat(m.subject()).doesNotContain("email.");
        });
    }

    @Test
    void userInput_isEscapedInHtml() {
        tx.executeWithoutResult(s -> outbox.enqueue(
                null,
                EmailTemplate.INVITE,
                "a@a.test",
                "th",
                Map.of("link", LINK, "name", "<script>alert(1)</script>", "shopName", "<b>x</b>")));
        worker.runOnce();
        assertThat(mail.sent().getFirst().html())
                .doesNotContain("<script>", "<b>x</b>")
                .contains("&lt;script&gt;");
    }

    // The payload holds a one-time link; it must not stay readable in the DB after sending.
    @Test
    void payload_isClearedAfterSending() {
        enqueue("a@a.test", "th", EmailTemplate.RESET_PASSWORD);
        worker.runOnce();
        assertThat(jdbc.sql("SELECT payload::text FROM notification_outbox")
                        .query(String.class)
                        .single())
                .isEqualTo("{}");
    }

    @Test
    void failure_backsOffThenDeadAfterMaxAttempts() {
        enqueue("a@a.test", "th", EmailTemplate.INVITE);
        mail.failNext(5);
        for (int attempt = 1; attempt <= 5; attempt++) {
            assertThat(worker.runOnce()).isZero();
            assertThat(attempts()).isEqualTo(attempt);
            assertThat(statuses()).containsExactly(attempt < 5 ? "FAILED" : "DEAD");
            worker.runOnce();
            assertThat(attempts()).as("no retry before backoff").isEqualTo(attempt);
            clock.advance(Duration.ofMinutes(1L << attempt));
        }
        assertThat(jdbc.sql("SELECT last_error FROM notification_outbox")
                        .query(String.class)
                        .single())
                .contains("smtp down");
        clock.advance(Duration.ofDays(1));
        assertThat(worker.runOnce()).isZero();
    }

    @Test
    void oneBrokenMessage_doesNotBlockTheOthers() {
        jdbc.sql("""
                        INSERT INTO notification_outbox (template, recipient, payload, next_attempt_at)
                        VALUES ('NO_SUCH_TEMPLATE', 'x@a.test', '{}', '2020-01-01')
                        """).update();
        enqueue("ok@a.test", "th", EmailTemplate.INVITE);
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(statuses()).containsExactly("FAILED", "SENT");
    }

    @Test
    void twoWorkersInParallel_neverSendSameMessageTwice() throws Exception {
        for (int i = 0; i < 12; i++) {
            enqueue("u" + i + "@a.test", "th", EmailTemplate.INVITE);
        }
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> runs = List.of(pool.submit(() -> run(start)), pool.submit(() -> run(start)));
            start.countDown();
            assertThat(runs.get(0).get() + runs.get(1).get()).isEqualTo(12);
        }
        assertThat(mail.sent())
                .extracting(CapturingEmailSender.Sent::to)
                .doesNotHaveDuplicates()
                .hasSize(12);
    }

    private int run(CountDownLatch start) throws InterruptedException {
        start.await();
        return worker.runOnce();
    }

    private void enqueue(String to, String locale, EmailTemplate template) {
        tx.executeWithoutResult(s -> outbox.enqueue(
                null, template, to, locale, Map.of("link", LINK, "name", "Somchai", "shopName", "Cafe")));
    }

    private List<String> statuses() {
        return jdbc.sql("SELECT status FROM notification_outbox ORDER BY id")
                .query(String.class)
                .list();
    }

    private int attempts() {
        return jdbc.sql("SELECT attempts FROM notification_outbox")
                .query(Integer.class)
                .single();
    }
}
