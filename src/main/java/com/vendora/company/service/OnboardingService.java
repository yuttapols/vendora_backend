package com.vendora.company.service;

import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.company.dto.OnboardingStatusDto;
import com.vendora.company.entity.Company;
import com.vendora.company.repository.BusinessHourRepository;
import com.vendora.company.repository.CompanyRepository;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OnboardingService {

    private final CompanyRepository companies;
    private final BusinessHourRepository hours;
    private final CompanySettingsService settings;
    private final AuditLogService audit;
    private final Clock clock;

    public OnboardingService(
            CompanyRepository companies,
            BusinessHourRepository hours,
            CompanySettingsService settings,
            AuditLogService audit,
            Clock clock) {
        this.companies = companies;
        this.hours = hours;
        this.settings = settings;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public OnboardingStatusDto status(long companyId) {
        Company company = companies.findById(companyId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return new OnboardingStatusDto(
                company.getPhone() != null,
                company.getLogoImageId() != null,
                hours.existsByCompanyIdAndClosedFalse(companyId),
                settings.payment(companyId).anyMethodEnabled(),
                company.getThemePreset() != null,
                company.isPublished());
    }

    @Transactional
    public OnboardingStatusDto publish(long companyId) {
        Company company =
                companies.findWithLockById(companyId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!settings.payment(companyId).anyMethodEnabled()) {
            throw new BusinessException(ErrorCode.PUBLISH_REQUIREMENTS);
        }
        if (!company.isPublished()) {
            company.publish(clock.instant());
            audit.record(AuditAction.SHOP_PUBLISHED, companyId, "COMPANY", companyId, null);
        }
        return status(companyId);
    }
}
