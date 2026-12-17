package com.vendora.loyalty.service;

import com.vendora.loyalty.entity.PointTransaction;
import com.vendora.loyalty.model.Member;
import com.vendora.loyalty.repository.PointTransactionRepository;
import com.vendora.loyalty.repository.PointsQueries;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Design ITER6 §1: what ordering and payment read about a member, instead of the customers table. The search of the
// member list (CU1) is in AdminCustomerService, which also needs the email and the paging.
@Service
@Transactional(readOnly = true)
public class MemberLookup {

    private final PointsQueries queries;
    private final PointTransactionRepository transactions;

    public MemberLookup(PointsQueries queries, PointTransactionRepository transactions) {
        this.queries = queries;
        this.transactions = transactions;
    }

    // Empty when the id is not a member of this shop.
    public Optional<Member> member(long companyId, long customerId) {
        return queries.member(companyId, customerId);
    }

    // Design ITER6 §10.3: the points a PAID payment earned, 0 when it earned none. The repository is scoped to the
    // current shop by @TenantId.
    public int pointsEarned(long paymentId) {
        return transactions
                .findEarnOfPayment(paymentId)
                .map(PointTransaction::getPoints)
                .orElse(0);
    }
}
