package com.vendora.payment.service;

import com.vendora.ordering.model.PaymentSummary;
import com.vendora.ordering.service.BillPayments;
import com.vendora.payment.entity.Payment;
import com.vendora.payment.model.PaymentStatus;
import com.vendora.payment.repository.PaymentRepository;
import java.time.Clock;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// What ordering needs from payments. companyId is the current tenant, which already scopes the repository.
@Component
class PaymentLedger implements BillPayments {

    private final PaymentRepository payments;
    // Looked up when used: PaymentConfirmation needs BillAccess, whose views need this class.
    private final ObjectProvider<PaymentConfirmation> confirmation;
    private final Clock clock;

    PaymentLedger(PaymentRepository payments, ObjectProvider<PaymentConfirmation> confirmation, Clock clock) {
        this.payments = payments;
        this.confirmation = confirmation;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PaymentSummary> latest(long companyId, long billId) {
        return payments.findFirstByBillIdOrderByIdDesc(billId).map(PaymentLedger::toSummary);
    }

    // The slip stays with the rejected row: it is the evidence for a refund.
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void rejectPending(long companyId, long billId, String reason, Long staffIdOrNull) {
        payments.findByBillIdAndStatus(billId, PaymentStatus.PENDING)
                .ifPresent(p -> p.reject(reason, staffIdOrNull, clock.instant()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void closeZero(long companyId, long billId, Long staffIdOrNull) {
        confirmation.getObject().closeZero(companyId, billId, staffIdOrNull);
    }

    private static PaymentSummary toSummary(Payment p) {
        return new PaymentSummary(
                p.getId(),
                p.getMethod().name(),
                p.getAmountSatang(),
                p.getStatus().name(),
                p.hasSlip(),
                p.getRejectReason(),
                p.getCreatedAt());
    }
}
