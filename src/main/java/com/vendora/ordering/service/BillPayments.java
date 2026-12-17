package com.vendora.ordering.service;

import com.vendora.ordering.model.PaymentSummary;
import java.util.Optional;

// Implemented by the payment module, which depends on ordering and not the other way round.
public interface BillPayments {

    Optional<PaymentSummary> latest(long companyId, long billId);

    // Rejects the PENDING payment of the bill, if any, and keeps its slip as evidence for a refund. Runs in the
    // caller's transaction, which already holds the lock on the bill and sets bills.payment_status itself.
    void rejectPending(long companyId, long billId, String reason, Long staffIdOrNull);

    // Design ITER6 §4.4: closes an OPEN, UNPAID bill whose subtotal is > 0 and total is 0 with a payment NONE, a
    // receipt and the sale, in the caller's transaction, which holds the lock on the bill. staffIdOrNull: the staff
    // whose action brought the total to 0, or null.
    void closeZero(long companyId, long billId, Long staffIdOrNull);
}
