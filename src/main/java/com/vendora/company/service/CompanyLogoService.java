package com.vendora.company.service;

import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimitService;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.company.dto.LogoDto;
import com.vendora.company.entity.Company;
import com.vendora.company.repository.CompanyRepository;
import com.vendora.image.model.LogoUrls;
import com.vendora.image.service.ImageService;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

// Not transactional: ImageService uploads first, then opens the transaction around the attach step.
@Service
public class CompanyLogoService {

    private final CompanyRepository companies;
    private final ImageService images;
    private final AuditLogService audit;
    private final RateLimitService rateLimits;

    public CompanyLogoService(
            CompanyRepository companies, ImageService images, AuditLogService audit, RateLimitService rateLimits) {
        this.companies = companies;
        this.images = images;
        this.audit = audit;
        this.rateLimits = rateLimits;
    }

    public LogoDto logo(long companyId) {
        LogoUrls urls = images.logoUrls(companyId, company(companyId).getLogoImageId());
        return new LogoDto(urls.logoUrl(), urls.receiptLogoUrl());
    }

    public LogoDto change(long companyId, CurrentPrincipal actor, MultipartFile file) {
        rateLimits.consume(RateLimitRule.LOGO_UPLOAD, String.valueOf(companyId));
        images.replaceLogo(companyId, actor, file, imageId -> {
            Long old = company(companyId).changeLogo(imageId);
            audit.record(
                    AuditAction.SETTINGS_UPDATED,
                    companyId,
                    "COMPANY",
                    companyId,
                    Map.of("section", "logo", "fields", List.of("logo")));
            return old;
        });
        return logo(companyId);
    }

    private Company company(long companyId) {
        return companies.findById(companyId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }
}
