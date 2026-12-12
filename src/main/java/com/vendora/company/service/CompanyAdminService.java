package com.vendora.company.service;

import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.persistence.AfterCommit;
import com.vendora.common.tenant.CompanyStatus;
import com.vendora.common.tenant.CompanyStatusCache;
import com.vendora.common.tenant.ShopSlugResolver;
import com.vendora.company.dto.CompanyAdminDto;
import com.vendora.company.dto.CompanyAdminPatch;
import com.vendora.company.entity.Company;
import com.vendora.company.entity.ShopType;
import com.vendora.company.mapper.CompanySettingsMapper;
import com.vendora.company.repository.CompanyRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Shop changes made by SUPER_ADMIN from the console. The audit actor comes from the security context.
@Service
@Transactional
public class CompanyAdminService {

    private final CompanyRepository companies;
    private final CompanyCreator creator;
    private final CompanySettingsMapper mapper;
    private final CompanyStatusCache statusCache;
    private final ShopSlugResolver slugs;
    private final AuditLogService audit;
    private final JdbcClient jdbc;
    private final Clock clock;

    public CompanyAdminService(
            CompanyRepository companies,
            CompanyCreator creator,
            CompanySettingsMapper mapper,
            CompanyStatusCache statusCache,
            ShopSlugResolver slugs,
            AuditLogService audit,
            JdbcClient jdbc,
            Clock clock) {
        this.companies = companies;
        this.creator = creator;
        this.mapper = mapper;
        this.statusCache = statusCache;
        this.slugs = slugs;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public CompanyAdminDto detail(long companyId) {
        return mapper.toAdmin(find(companyId));
    }

    // Created ACTIVE: Vendora vouches for the owner, so no email verification.
    public CompanyAdminDto create(String slug, String name, String shopType, String locale) {
        Company company = creator.create(slug, name, ShopType.valueOf(shopType), locale);
        company.activate();
        audit.record(AuditAction.COMPANY_CREATED, company.getId(), "COMPANY", company.getId(), Map.of("slug", slug));
        return mapper.toAdmin(company);
    }

    public CompanyAdminDto patch(long companyId, CompanyAdminPatch patch) {
        Company company = find(companyId);
        List<String> changed = new ArrayList<>();
        String name = pick(patch.name(), company.getName(), "name", changed);
        String nameEn = pick(patch.nameEn(), company.getNameEn(), "nameEn", changed);
        String phone = pick(patch.phone(), company.getPhone(), "phone", changed);
        String address = pick(patch.address(), company.getAddress(), "address", changed);
        String taxId = pick(patch.taxId(), company.getTaxId(), "taxId", changed);
        String locale = pick(patch.defaultLocale(), company.getDefaultLocale(), "defaultLocale", changed);
        company.updateProfile(name, nameEn, phone, address, taxId, locale);
        if (patch.shopType() != null
                && !patch.shopType().equals(company.getShopType().name())) {
            changeShopType(company, ShopType.valueOf(patch.shopType()));
            changed.add("shopType");
        }
        if (!changed.isEmpty()) {
            audit.record(AuditAction.COMPANY_UPDATED, companyId, "COMPANY", companyId, Map.of("fields", changed));
        }
        return detail(companyId);
    }

    public void suspend(long companyId, String reason) {
        Company company = find(companyId);
        if (company.getStatus() == CompanyStatus.SUSPENDED) {
            return;
        }
        company.suspend(reason);
        evictAfterCommit(company);
        audit.record(AuditAction.COMPANY_SUSPENDED, companyId, "COMPANY", companyId, Map.of("reason", reason));
    }

    public void activate(long companyId) {
        Company company = find(companyId);
        if (company.getStatus() == CompanyStatus.ACTIVE) {
            return;
        }
        company.activate();
        evictAfterCommit(company);
        audit.record(AuditAction.COMPANY_ACTIVATED, companyId, "COMPANY", companyId, null);
    }

    // BR-C3: orders keep the shop type they were placed under.
    private void changeShopType(Company company, ShopType shopType) {
        boolean hasOrders =
                Boolean.TRUE.equals(jdbc.sql("SELECT EXISTS (SELECT 1 FROM orders WHERE company_id = :companyId)")
                        .param("companyId", company.getId())
                        .query(Boolean.class)
                        .single());
        if (hasOrders) {
            throw new BusinessException(ErrorCode.SHOP_TYPE_LOCKED);
        }
        companies.changeShopType(company.getId(), shopType, clock.instant());
    }

    // Staff and storefront see the new status at once instead of after the cache TTL.
    private void evictAfterCommit(Company company) {
        long id = company.getId();
        String slug = company.getSlug();
        AfterCommit.run(() -> {
            statusCache.evict(id);
            slugs.evict(slug);
        });
    }

    private static String pick(String requested, String current, String field, List<String> changed) {
        if (requested == null || Objects.equals(requested, current)) {
            return current;
        }
        changed.add(field);
        return requested;
    }

    private Company find(long companyId) {
        return companies.findById(companyId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }
}
