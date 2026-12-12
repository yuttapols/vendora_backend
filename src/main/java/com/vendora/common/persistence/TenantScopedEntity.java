package com.vendora.common.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import org.hibernate.annotations.TenantId;

// company_id is filled and filtered by Hibernate from TenantContext.
@MappedSuperclass
public abstract class TenantScopedEntity extends BaseEntity {

    @TenantId
    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    public Long getCompanyId() {
        return companyId;
    }
}
