package com.vendora.ordering.service;

import com.vendora.ordering.model.PaymentSummary;
import java.util.Optional;
import org.springframework.stereotype.Component;

// Stand-in until the payment module (3.3) brings the real one; delete this class in that commit.
@Component
class NoBillPayments implements BillPayments {

    @Override
    public Optional<PaymentSummary> latest(long companyId, long billId) {
        return Optional.empty();
    }

    @Override
    public void rejectPending(long companyId, long billId, String reason, Long staffIdOrNull) {}
}
