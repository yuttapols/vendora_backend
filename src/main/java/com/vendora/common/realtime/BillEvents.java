package com.vendora.common.realtime;

import com.vendora.common.persistence.AfterCommit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

// The single way to announce a change of a bill. Must be called inside the transaction that makes the change.
@Component
public class BillEvents {

    private static final Logger log = LoggerFactory.getLogger(BillEvents.class);

    private final ApplicationEventPublisher publisher;

    public BillEvents(ApplicationEventPublisher publisher) {
        this.publisher = publisher;
    }

    public void publishAfterCommit(long companyId, long billId, BillEvent.Type type) {
        AfterCommit.run(() -> {
            try {
                publisher.publishEvent(new BillEvent(companyId, billId, type));
            } catch (RuntimeException e) {
                // The change is already saved; a broken listener must not turn it into an error.
                log.error("Bill event {} of company {} was not delivered", type, companyId, e);
            }
        });
    }
}
