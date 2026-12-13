package com.vendora.ordering.service;

import com.vendora.common.event.CustomerRegistered;
import com.vendora.ordering.repository.OrderQueries;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// BR-U7: runs inside the registration transaction, so the account and its earlier orders appear together.
@Component
public class GuestOrderLinker {

    private final OrderQueries queries;

    public GuestOrderLinker(OrderQueries queries) {
        this.queries = queries;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(CustomerRegistered event) {
        queries.linkGuest(event.companyId(), event.guestId(), event.customerId());
    }
}
