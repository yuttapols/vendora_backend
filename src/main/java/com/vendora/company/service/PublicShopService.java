package com.vendora.company.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.tenant.CompanyStatus;
import com.vendora.company.dto.PaymentSettingsDto;
import com.vendora.company.dto.PublicShopDto;
import com.vendora.company.entity.BusinessHour;
import com.vendora.company.entity.Company;
import com.vendora.company.mapper.CompanySettingsMapper;
import com.vendora.company.repository.BusinessHourRepository;
import com.vendora.company.repository.CompanyRepository;
import com.vendora.image.service.ImageService;
import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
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
        return dto(c, week, closedReason(c, week), methods(settings.payment(companyId)));
    }

    // BR-C5.
    private String closedReason(Company c, List<BusinessHour> week) {
        if (c.isTemporarilyClosed()) {
            return "TEMPORARILY_CLOSED";
        }
        return BusinessHoursEvaluator.isOpen(week, ZoneId.of(c.getTimezone()), clock.instant())
                ? null
                : "OUTSIDE_HOURS";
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
                        .toList());
    }

    private static List<String> methods(PaymentSettingsDto payment) {
        List<String> methods = new ArrayList<>();
        if (payment.cashEnabled()) {
            methods.add("CASH");
        }
        if (payment.promptpayEnabled()) {
            methods.add("PROMPTPAY");
        }
        if (payment.bankTransferEnabled()) {
            methods.add("BANK_TRANSFER");
        }
        return methods;
    }
}
