package com.vendora.company.service;

import com.vendora.common.persistence.AfterCommit;
import com.vendora.common.tenant.CompanyStatusCache;
import com.vendora.company.entity.CompanyStatus;
import com.vendora.company.repository.CompanyRepository;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Company status changes (BR-C4).
@Service
public class CompanyLifecycleService {

    private final CompanyRepository companies;
    private final CompanyStatusCache statusCache;
    private final Clock clock;

    public CompanyLifecycleService(CompanyRepository companies, CompanyStatusCache statusCache, Clock clock) {
        this.companies = companies;
        this.statusCache = statusCache;
        this.clock = clock;
    }

    // Never lifts a suspension. Returns false when the company was not pending.
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean activatePending(long companyId) {
        int updated = companies.changeStatus(
                companyId, CompanyStatus.PENDING_VERIFICATION, CompanyStatus.ACTIVE, clock.instant());
        AfterCommit.run(() -> statusCache.evict(companyId));
        return updated == 1;
    }
}
