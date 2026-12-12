package com.vendora.common.notification;

import com.vendora.common.config.VendoraProperties;
import com.vendora.common.security.Masking;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

// At-least-once delivery: a crash between SMTP and markSent resends after the lease ends.
@Component
public class OutboxWorker {

    private static final Logger log = LoggerFactory.getLogger(OutboxWorker.class);
    private static final Duration LEASE = Duration.ofMinutes(2);
    private static final int MAX_ERROR = 1000;

    private final OutboxRepository outbox;
    private final EmailSender sender;
    private final SpringTemplateEngine templates;
    private final MessageSource messages;
    private final JsonMapper json;
    private final VendoraProperties.Outbox config;
    private final Clock clock;

    OutboxWorker(
            OutboxRepository outbox,
            EmailSender sender,
            SpringTemplateEngine templates,
            MessageSource messages,
            JsonMapper json,
            VendoraProperties props,
            Clock clock) {
        this.outbox = outbox;
        this.sender = sender;
        this.templates = templates;
        this.messages = messages;
        this.json = json;
        this.config = props.outbox();
        this.clock = clock;
    }

    @Scheduled(
            fixedDelayString = "${vendora.outbox.poll-interval}",
            initialDelayString = "${vendora.outbox.poll-interval}")
    void poll() {
        try {
            runOnce();
        } catch (RuntimeException e) {
            log.error("Outbox poll failed, retrying at the next interval", e);
        }
    }

    public int runOnce() {
        int sent = 0;
        for (int i = 0; i < config.batchSize(); i++) {
            Instant now = clock.instant();
            Optional<OutboxMessage> next = outbox.claimNext(now, now.plus(LEASE));
            if (next.isEmpty()) {
                break;
            }
            if (deliver(next.get())) {
                sent++;
            }
        }
        return sent;
    }

    private boolean deliver(OutboxMessage m) {
        try {
            EmailTemplate template = EmailTemplate.valueOf(m.template());
            Locale locale = Locale.forLanguageTag(m.locale());
            Map<String, Object> payload = json.readValue(m.payload(), new TypeReference<>() {});
            String html = templates.process(template.view(m.locale()), new Context(locale, payload));
            sender.send(m.recipient(), messages.getMessage(template.subjectKey(), null, locale), html);
        } catch (RuntimeException e) {
            fail(m, e);
            return false;
        }
        outbox.markSent(m.id(), clock.instant());
        log.info("Email {} #{} sent to {}", m.template(), m.id(), Masking.email(m.recipient()));
        return true;
    }

    private void fail(OutboxMessage m, RuntimeException e) {
        int attempts = m.attempts() + 1;
        boolean dead = attempts > config.retryDelays().size();
        Instant now = clock.instant();
        String error = e.toString();
        outbox.markFailed(
                m.id(),
                attempts,
                dead,
                dead ? now : now.plus(config.retryDelays().get(attempts - 1)),
                error.substring(0, Math.min(error.length(), MAX_ERROR)));
        if (dead) {
            log.error("Email {} #{} is DEAD after {} attempts: {}", m.template(), m.id(), attempts, error);
        } else {
            log.warn("Email {} #{} failed, attempt {}: {}", m.template(), m.id(), attempts, error);
        }
    }
}
