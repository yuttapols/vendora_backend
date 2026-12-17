package com.vendora.company.service;

import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.audit.ChangedFields;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.persistence.AfterCommit;
import com.vendora.common.tenant.ShopSlugResolver;
import com.vendora.common.tenant.SlugPolicy;
import com.vendora.company.dto.BusinessHourDto;
import com.vendora.company.dto.DiscountSettingsDto;
import com.vendora.company.dto.OrderingSettingsDto;
import com.vendora.company.dto.PaymentSettingsDto;
import com.vendora.company.dto.PointsSettingsDto;
import com.vendora.company.dto.ProfileDto;
import com.vendora.company.dto.ReceiptSettingsDto;
import com.vendora.company.dto.ThemeDto;
import com.vendora.company.entity.BusinessHour;
import com.vendora.company.entity.Company;
import com.vendora.company.entity.CompanyPaymentSettings;
import com.vendora.company.entity.ThemePreset;
import com.vendora.company.mapper.CompanySettingsMapper;
import com.vendora.company.repository.BusinessHourRepository;
import com.vendora.company.repository.CompanyPaymentSettingsRepository;
import com.vendora.company.repository.CompanyRepository;
import com.vendora.image.service.ImageService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CompanySettingsService {

    private static final Duration SLUG_CHANGE_INTERVAL = Duration.ofDays(30);
    private static final Set<Integer> WEEK = Set.of(1, 2, 3, 4, 5, 6, 7);

    private final CompanyRepository companies;
    private final CompanyPaymentSettingsRepository payments;
    private final BusinessHourRepository hours;
    private final CompanySettingsMapper mapper;
    private final ShopSlugResolver slugs;
    private final AuditLogService audit;
    private final ImageService images;
    private final Clock clock;

    public CompanySettingsService(
            CompanyRepository companies,
            CompanyPaymentSettingsRepository payments,
            BusinessHourRepository hours,
            CompanySettingsMapper mapper,
            ShopSlugResolver slugs,
            AuditLogService audit,
            ImageService images,
            Clock clock) {
        this.companies = companies;
        this.payments = payments;
        this.hours = hours;
        this.mapper = mapper;
        this.slugs = slugs;
        this.audit = audit;
        this.images = images;
        this.clock = clock;
    }

    public ProfileDto profile(long companyId) {
        return mapper.toProfile(company(companyId));
    }

    @Transactional
    public ProfileDto updateProfile(long companyId, ProfileDto dto) {
        Company company = company(companyId);
        ProfileDto before = mapper.toProfile(company);
        if (!dto.slug().equals(company.getSlug())) {
            changeSlug(company, dto.slug());
        }
        company.updateProfile(dto.name(), dto.nameEn(), dto.phone(), dto.address(), dto.taxId(), dto.defaultLocale());
        auditChange(companyId, "profile", ChangedFields.between(before, dto));
        return dto;
    }

    public ThemeDto theme(long companyId) {
        return mapper.toTheme(company(companyId));
    }

    @Transactional
    public ThemeDto updateTheme(long companyId, ThemeDto dto) {
        Company company = company(companyId);
        ThemeDto before = mapper.toTheme(company);
        company.changeTheme(ThemePreset.fromDb(dto.preset()), dto.primaryHex());
        auditChange(companyId, "theme", ChangedFields.between(before, dto));
        return dto;
    }

    @Transactional
    public void updateOpenState(long companyId, boolean temporarilyClosed) {
        Company company = company(companyId);
        if (company.isTemporarilyClosed() == temporarilyClosed) {
            return;
        }
        company.setTemporarilyClosed(temporarilyClosed);
        audit.record(
                AuditAction.SETTINGS_UPDATED,
                companyId,
                "COMPANY",
                companyId,
                Map.of("section", "open-state", "temporarilyClosed", temporarilyClosed));
    }

    public OrderingSettingsDto ordering(long companyId) {
        return ordering(company(companyId));
    }

    // Read from the DB on every order and stock change, so it applies from the next request.
    @Transactional
    public OrderingSettingsDto updateOrdering(long companyId, OrderingSettingsDto dto) {
        Company company = company(companyId);
        OrderingSettingsDto before = ordering(company);
        company.setEmployeeCanAdjustStock(dto.employeeCanAdjustStock());
        if (dto.queuePrefix() != null) {
            company.setQueuePrefix(dto.queuePrefix());
        }
        if (dto.tableOrderRequiresOpenBill() != null) {
            company.setTableOrderRequiresOpenBill(dto.tableOrderRequiresOpenBill());
        }
        if (dto.employeeCanViewReports() != null) {
            company.setEmployeeCanViewReports(dto.employeeCanViewReports());
        }
        OrderingSettingsDto after = ordering(company);
        auditChange(companyId, "ordering", ChangedFields.between(before, after));
        return after;
    }

    private static OrderingSettingsDto ordering(Company c) {
        return new OrderingSettingsDto(
                c.isEmployeeCanAdjustStock(),
                c.getQueuePrefix(),
                c.isTableOrderRequiresOpenBill(),
                c.isEmployeeCanViewReports());
    }

    // Design ITER5 §1: the shop as printed on a receipt issued now. Read inside the transaction that confirms the
    // payment; the logo URL is built from the image row, there is no HTTP call.
    public ReceiptShop receiptShop(long companyId) {
        Company c = company(companyId);
        return new ReceiptShop(
                c.getName(),
                c.getNameEn(),
                c.getPhone(),
                c.getAddress(),
                c.getTaxId(),
                images.logoUrls(companyId, c.getLogoImageId()).receiptLogoUrl(),
                c.getReceiptFooter(),
                c.getSlug());
    }

    // Design ITER6 §4.1: the rates read at the moment points are earned or redeemed (BR-PT6).
    public PointsRates points(long companyId) {
        Company c = company(companyId);
        return new PointsRates(c.isPointsEnabled(), c.getPointsEarnSatangPerPoint(), c.getPointsRedeemSatangPerPoint());
    }

    // PT1.
    public PointsSettingsDto pointsSettings(long companyId) {
        return pointsSettings(company(companyId));
    }

    // PT2 (design ITER6 §8). Applies to bills paid or redeemed after the save (BR-PT6): rates are read when used,
    // and an open bill keeps the worth of points already redeemed on it. Points off stops earning and new
    // redemptions only. No cache holds these values: the public shop and the rates are read from the DB.
    @Transactional
    public PointsSettingsDto updatePointsSettings(long companyId, PointsSettingsDto dto) {
        Company company = company(companyId);
        PointsSettingsDto before = pointsSettings(company);
        company.changePoints(dto.enabled(), dto.earnSatangPerPoint(), dto.redeemSatangPerPoint());
        PointsSettingsDto after = pointsSettings(company);
        auditValues(companyId, "points", before, after);
        return after;
    }

    private static PointsSettingsDto pointsSettings(Company c) {
        return new PointsSettingsDto(
                c.isPointsEnabled(), c.getPointsEarnSatangPerPoint(), c.getPointsRedeemSatangPerPoint());
    }

    // DS1. Also what the special discount of an employee is checked against (design ITER6 §7 step 4).
    public DiscountSettingsDto discountSettings(long companyId) {
        return discountSettings(company(companyId));
    }

    // DS2. The caps are checked when a discount is given, so a new cap does not change a discount already given.
    @Transactional
    public DiscountSettingsDto updateDiscountSettings(long companyId, DiscountSettingsDto dto) {
        Company company = company(companyId);
        DiscountSettingsDto before = discountSettings(company);
        company.changeEmployeeDiscountCaps(
                dto.employeeMaxSatang(), dto.employeeMaxPercent().shortValue());
        DiscountSettingsDto after = discountSettings(company);
        auditValues(companyId, "discounts", before, after);
        return after;
    }

    private static DiscountSettingsDto discountSettings(Company c) {
        return new DiscountSettingsDto(c.getEmployeeDiscountMaxSatang(), (int) c.getEmployeeDiscountMaxPercent());
    }

    public ReceiptSettingsDto receiptSettings(long companyId) {
        return receiptSettings(company(companyId));
    }

    // ST2 (design ITER5 §4.2). Applies to receipts issued after the save only: an issued receipt keeps the footer of
    // its snapshot. paperWidth and ticketShowPrice are read on every print.
    @Transactional
    public ReceiptSettingsDto updateReceiptSettings(long companyId, ReceiptSettingsDto dto) {
        Integer width = dto.paperWidth();
        if (width == null || (width != 58 && width != 80)) {
            throw new InvalidFieldsException(List.of(new InvalidField("paperWidth", "Pattern", "validation.oneOf")));
        }
        Company company = company(companyId);
        ReceiptSettingsDto before = receiptSettings(company);
        company.changeReceiptSettings(width.shortValue(), dto.footer(), dto.ticketShowPrice());
        ReceiptSettingsDto after = receiptSettings(company);
        auditChange(companyId, "receipt", ChangedFields.between(before, after));
        return after;
    }

    private static ReceiptSettingsDto receiptSettings(Company c) {
        return new ReceiptSettingsDto(
                (int) c.getReceiptPaperWidth(), c.getReceiptFooter(), c.isKitchenTicketShowPrice());
    }

    public PaymentSettingsDto payment(long companyId) {
        return mapper.toPayment(paymentSettings(companyId));
    }

    @Transactional
    public PaymentSettingsDto updatePayment(long companyId, PaymentSettingsDto dto) {
        requireDetailsOfEnabledMethods(dto);
        Company company =
                companies.findWithLockById(companyId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (company.isPublished() && !dto.anyMethodEnabled()) {
            throw new BusinessException(ErrorCode.PUBLISH_REQUIREMENTS);
        }
        CompanyPaymentSettings settings = paymentSettings(companyId);
        PaymentSettingsDto before = mapper.toPayment(settings);
        settings.apply(dto);
        auditChange(companyId, "payment", ChangedFields.between(before, dto));
        return dto;
    }

    public List<BusinessHourDto> businessHours(long companyId) {
        return hours.findByCompanyIdOrderByDayOfWeek(companyId).stream()
                .map(mapper::toHour)
                .toList();
    }

    @Transactional
    public List<BusinessHourDto> updateBusinessHours(long companyId, List<BusinessHourDto> days) {
        validateWeek(days);
        List<BusinessHourDto> before = businessHours(companyId);
        hours.saveAllAndFlush(days.stream()
                .map(d -> new BusinessHour(companyId, d.dayOfWeek(), d.closed(), d.open(), d.close()))
                .toList());
        List<BusinessHourDto> after = businessHours(companyId);
        auditChange(companyId, "business-hours", before.equals(after) ? List.of() : List.of("days"));
        return after;
    }

    // BR-C2. The first change after signup is always allowed.
    private void changeSlug(Company company, String slug) {
        if (SlugPolicy.check(slug).isPresent()) {
            throw new BusinessException(ErrorCode.SLUG_RESERVED);
        }
        Instant now = clock.instant();
        Instant last = company.getSlugChangedAt();
        if (last != null && last.plus(SLUG_CHANGE_INTERVAL).isAfter(now)) {
            throw new BusinessException(ErrorCode.SLUG_CHANGE_TOO_SOON);
        }
        String old = company.getSlug();
        company.changeSlug(slug, now);
        AfterCommit.run(() -> {
            slugs.evict(old);
            slugs.evict(slug);
        });
    }

    // BR-C7.
    private static void requireDetailsOfEnabledMethods(PaymentSettingsDto dto) {
        List<InvalidField> errors = new ArrayList<>();
        if (dto.promptpayEnabled() && dto.promptpayId() == null) {
            errors.add(InvalidField.required("promptpayId"));
        }
        if (dto.bankTransferEnabled()) {
            if (dto.bankName() == null) {
                errors.add(InvalidField.required("bankName"));
            }
            if (dto.bankAccountName() == null) {
                errors.add(InvalidField.required("bankAccountName"));
            }
            if (dto.bankAccountNo() == null) {
                errors.add(InvalidField.required("bankAccountNo"));
            }
        }
        InvalidFieldsException.throwIfAny(errors);
    }

    private static void validateWeek(List<BusinessHourDto> days) {
        boolean fullWeek = days.size() == WEEK.size()
                && days.stream().allMatch(Objects::nonNull)
                && days.stream()
                        .map(BusinessHourDto::dayOfWeek)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet())
                        .equals(WEEK);
        if (!fullWeek) {
            throw new InvalidFieldsException(
                    List.of(new InvalidField("days", "SevenDays", "validation.businessHours.sevenDays")));
        }
        List<InvalidField> errors = new ArrayList<>();
        for (int i = 0; i < days.size(); i++) {
            BusinessHourDto day = days.get(i);
            String prefix = "days[" + i + "].";
            if (day.closed() == null) {
                errors.add(InvalidField.required(prefix + "closed"));
            } else if (!day.closed()) {
                if (day.open() == null) {
                    errors.add(InvalidField.required(prefix + "open"));
                }
                if (day.close() == null) {
                    errors.add(InvalidField.required(prefix + "close"));
                } else if (day.close().equals(day.open())) {
                    errors.add(new InvalidField(prefix + "close", "SameTime", "validation.businessHours.sameTime"));
                }
            }
        }
        InvalidFieldsException.throwIfAny(errors);
    }

    private void auditChange(long companyId, String section, List<String> fields) {
        if (!fields.isEmpty()) {
            audit.record(
                    AuditAction.SETTINGS_UPDATED,
                    companyId,
                    "COMPANY",
                    companyId,
                    Map.of("section", section, "fields", fields));
        }
    }

    // Design ITER6 §8: the values before and after, which are rates and caps, not personal data.
    private void auditValues(long companyId, String section, Object before, Object after) {
        if (!before.equals(after)) {
            audit.record(
                    AuditAction.SETTINGS_UPDATED,
                    companyId,
                    "COMPANY",
                    companyId,
                    Map.of("section", section, "before", before, "after", after));
        }
    }

    private Company company(long companyId) {
        return companies.findById(companyId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private CompanyPaymentSettings paymentSettings(long companyId) {
        return payments.findById(companyId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }
}
