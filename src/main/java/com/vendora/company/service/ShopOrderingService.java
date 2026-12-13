package com.vendora.company.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.tenant.CompanyStatus;
import com.vendora.company.dto.PaymentSettingsDto;
import com.vendora.company.entity.Company;
import com.vendora.company.repository.BusinessHourRepository;
import com.vendora.company.repository.CompanyRepository;
import java.time.Clock;
import java.time.ZoneId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Gate of every storefront order, table, bill and payment endpoint. Reads the database, never a cache.
@Service
@Transactional(readOnly = true)
public class ShopOrderingService {

    private final CompanyRepository companies;
    private final BusinessHourRepository hours;
    private final CompanySettingsService settings;
    private final Clock clock;

    public ShopOrderingService(
            CompanyRepository companies, BusinessHourRepository hours, CompanySettingsService settings, Clock clock) {
        this.companies = companies;
        this.hours = hours;
        this.settings = settings;
        this.clock = clock;
    }

    // mustBeOpen = true for new orders. false for what a customer may still do when the shop is closed or
    // unpublished (see a table, call for the bill); a suspended shop refuses both (design ITER3 §2.12).
    public OrderingShop require(long companyId, Capability capability, boolean mustBeOpen) {
        Company c = find(companyId);
        if (mustBeOpen && (!c.isPublished() || c.getStatus() == CompanyStatus.PENDING_VERIFICATION)) {
            throw new BusinessException(ErrorCode.SHOP_NOT_PUBLISHED);
        }
        requireNotSuspended(c);
        if (mustBeOpen
                && ShopOpenState.closedReason(c, hours.findByCompanyIdOrderByDayOfWeek(companyId), clock.instant())
                        != null) {
            throw new BusinessException(ErrorCode.SHOP_CLOSED);
        }
        if (!Capabilities.of(c.getShopType(), c.isPointsEnabled()).contains(capability)) {
            throw new BusinessException(ErrorCode.CAPABILITY_NOT_ENABLED);
        }
        return toShop(c);
    }

    // For existing orders and bills, which are reached by token whatever the shop type is.
    public OrderingShop requireNotSuspended(long companyId) {
        Company c = find(companyId);
        requireNotSuspended(c);
        return toShop(c);
    }

    private static void requireNotSuspended(Company c) {
        if (c.getStatus() == CompanyStatus.SUSPENDED) {
            throw new BusinessException(ErrorCode.COMPANY_SUSPENDED);
        }
    }

    private Company find(long companyId) {
        return companies.findById(companyId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private OrderingShop toShop(Company c) {
        PaymentSettingsDto payment = settings.payment(c.getId());
        return new OrderingShop(
                c.getId(),
                c.getName(),
                c.getNameEn(),
                c.getSlug(),
                ZoneId.of(c.getTimezone()),
                c.getQueuePrefix(),
                c.isTableOrderRequiresOpenBill(),
                payment.enabledMethods(),
                payment.slipUploadEnabled());
    }
}
