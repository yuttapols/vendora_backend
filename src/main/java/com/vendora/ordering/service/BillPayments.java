package com.vendora.ordering.service;

import com.vendora.ordering.model.PaymentSummary;
import java.util.Optional;

// Implemented by the payment module, which depends on ordering and not the other way round.
public interface BillPayments {

    Optional<PaymentSummary> latest(long companyId, long billId);

    // Rejects the PENDING payment of the bill, if any, and keeps its slip as evidence for a refund. Runs in the
    // caller's transaction, which already holds the lock on the bill and sets bills.payment_status itself.
    void rejectPending(long companyId, long billId, String reason, Long staffIdOrNull);
}
