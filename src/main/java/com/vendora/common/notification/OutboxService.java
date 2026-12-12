package com.vendora.common.notification;

import com.vendora.common.i18n.SupportedLocales;
import java.time.Clock;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class OutboxService {

    private final OutboxRepository outbox;
    private final JsonMapper json;
    private final Clock clock;

    OutboxService(OutboxRepository outbox, JsonMapper json, Clock clock) {
        this.outbox = outbox;
        this.json = json;
        this.clock = clock;
    }

    // MANDATORY: the mail is stored with the business change or not at all.
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(
            Long companyId, EmailTemplate template, String recipient, String locale, Map<String, Object> payload) {
        outbox.insert(
                companyId,
                template.name(),
                recipient,
                SupportedLocales.fromTag(locale).getLanguage(),
                json.writeValueAsString(payload),
                clock.instant());
    }
}
