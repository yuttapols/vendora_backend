package com.vendora.loyalty.service;

import com.vendora.loyalty.model.Member;
import com.vendora.loyalty.repository.PointsQueries;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Design ITER6 §1: what ordering and payment read about a member, instead of the customers table. The search of the
// member list (CU1) is added here by I6-C.
@Service
@Transactional(readOnly = true)
public class MemberLookup {

    private final PointsQueries queries;

    public MemberLookup(PointsQueries queries) {
        this.queries = queries;
    }

    // Empty when the id is not a member of this shop.
    public Optional<Member> member(long companyId, long customerId) {
        return queries.member(companyId, customerId);
    }
}
