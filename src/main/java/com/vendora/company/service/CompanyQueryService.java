package com.vendora.company.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.tenant.CompanyStatus;
import com.vendora.company.dto.CompanyAccessDto;
import com.vendora.company.dto.CompanySummaryDto;
import com.vendora.company.dto.ThemeDto;
import com.vendora.company.entity.Company;
import com.vendora.company.repository.CompanyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Read API of the company module; other modules must not use CompanyRepository directly.
@Service
@Transactional(readOnly = true)
public class CompanyQueryService {

    private final CompanyRepository companies;

    public CompanyQueryService(CompanyRepository companies) {
        this.companies = companies;
    }

    public CompanySummaryDto summary(long companyId) {
        return toSummary(find(companyId));
    }

    public CompanyAccessDto access(long companyId) {
        Company c = find(companyId);
        return new CompanyAccessDto(
                toSummary(c),
                Capabilities.of(c.getShopType(), c.isPointsEnabled()),
                c.isEmployeeCanAdjustStock(),
                c.isEmployeeCanViewReports());
    }

    // Customers may sign up and sign in only at an active, published shop.
    public CompanySummaryDto requireOpenToCustomers(long companyId) {
        Company c = find(companyId);
        if (c.getStatus() != CompanyStatus.ACTIVE || !c.isPublished()) {
            throw new BusinessException(ErrorCode.SHOP_NOT_PUBLISHED);
        }
        return toSummary(c);
    }

    private Company find(long companyId) {
        return companies.findById(companyId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private static CompanySummaryDto toSummary(Company c) {
        return new CompanySummaryDto(
                c.getId(),
                c.getSlug(),
                c.getName(),
                c.getShopType().name(),
                new ThemeDto(c.getThemePreset().dbValue(), c.getThemePrimaryHex()),
                c.getStatus().name());
    }
}
