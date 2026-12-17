package com.vendora.company.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.tenant.CompanyStatus;
import com.vendora.company.dto.PublicShopDto;
import com.vendora.company.entity.BusinessHour;
import com.vendora.company.entity.Company;
import com.vendora.company.mapper.CompanySettingsMapper;
import com.vendora.company.repository.BusinessHourRepository;
import com.vendora.company.repository.CompanyRepository;
import com.vendora.image.service.ImageService;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class PublicShopService {

    private final CompanyRepository companies;
    private final BusinessHourRepository hours;
    private final CompanySettingsService settings;
    private final CompanySettingsMapper mapper;
    private final ImageService images;
    private final Clock clock;

    public PublicShopService(
            CompanyRepository companies,
            BusinessHourRepository hours,
            CompanySettingsService settings,
            CompanySettingsMapper mapper,
            ImageService images,
            Clock clock) {
        this.companies = companies;
        this.hours = hours;
        this.settings = settings;
        this.mapper = mapper;
        this.images = images;
        this.clock = clock;
    }

    public PublicShopDto shop(long companyId) {
        Company c = companies.findById(companyId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!c.isPublished() || c.getStatus() == CompanyStatus.PENDING_VERIFICATION) {
            throw new BusinessException(ErrorCode.SHOP_NOT_PUBLISHED);
        }
        if (c.getStatus() == CompanyStatus.SUSPENDED) {
            return dto(c, null, "SUSPENDED", null);
        }
        List<BusinessHour> week = hours.findByCompanyIdOrderByDayOfWeek(companyId);
        return dto(
                c,
                week,
                ShopOpenState.closedReason(c, week, clock.instant()),
                settings.payment(companyId).enabledMethods());
    }

    private PublicShopDto dto(Company c, List<BusinessHour> week, String closedReason, List<String> methods) {
        return new PublicShopDto(
                c.getSlug(),
                c.getName(),
                c.getNameEn(),
                images.logoUrls(c.getId(), c.getLogoImageId()).logoUrl(),
                c.getShopType().name(),
                mapper.toTheme(c),
                c.getDefaultLocale(),
                week == null ? null : week.stream().map(mapper::toHour).toList(),
                c.getTimezone(),
                closedReason == null,
                closedReason,
                methods,
                Capabilities.of(c.getShopType(), c.isPointsEnabled()).stream()
                        .map(Enum::name)
                        .toList(),
                c.isPointsEnabled()
                        ? new PublicShopDto.Points(c.getPointsEarnSatangPerPoint(), c.getPointsRedeemSatangPerPoint())
                        : null);
    }
}
