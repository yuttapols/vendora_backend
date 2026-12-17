package com.vendora.company.entity;

import com.vendora.common.persistence.BaseEntity;
import com.vendora.common.tenant.CompanyStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "companies")
public class Company extends BaseEntity {

    @Column(nullable = false, columnDefinition = "citext")
    private String slug;

    @Column(name = "slug_changed_at")
    private Instant slugChangedAt;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "name_en", length = 120)
    private String nameEn;

    @Enumerated(EnumType.STRING)
    @Column(name = "shop_type", nullable = false, length = 20, updatable = false)
    private ShopType shopType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private CompanyStatus status = CompanyStatus.PENDING_VERIFICATION;

    @Column(name = "suspended_reason", length = 300)
    private String suspendedReason;

    @Column(nullable = false, length = 30)
    private String plan = "FREE";

    @Column(name = "trial_ends_at")
    private Instant trialEndsAt;

    @Column(name = "is_published", nullable = false)
    private boolean published;

    @Column(name = "is_temporarily_closed", nullable = false)
    private boolean temporarilyClosed;

    @Column(name = "onboarding_completed_at")
    private Instant onboardingCompletedAt;

    @Column(name = "logo_image_id")
    private Long logoImageId;

    @Column(length = 20)
    private String phone;

    @Column(length = 500)
    private String address;

    @Column(name = "tax_id", length = 13)
    private String taxId;

    @Column(nullable = false, length = 40)
    private String timezone = "Asia/Bangkok";

    @Column(name = "default_locale", nullable = false, length = 5)
    private String defaultLocale = "th";

    @Convert(converter = ThemePreset.JpaConverter.class)
    @Column(name = "theme_preset", nullable = false, length = 20)
    private ThemePreset themePreset = ThemePreset.VENDORA;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "theme_primary_hex", length = 7)
    private String themePrimaryHex;

    @Column(name = "queue_prefix", nullable = false, length = 3)
    private String queuePrefix = "A";

    @Column(name = "table_order_requires_open_bill", nullable = false)
    private boolean tableOrderRequiresOpenBill;

    @Column(name = "notify_new_order_email", nullable = false)
    private boolean notifyNewOrderEmail;

    @Column(name = "employee_can_adjust_stock", nullable = false)
    private boolean employeeCanAdjustStock;

    @Column(name = "employee_can_view_reports", nullable = false)
    private boolean employeeCanViewReports;

    @Column(name = "receipt_paper_width", nullable = false)
    private short receiptPaperWidth = 80;

    @Column(name = "receipt_footer", length = 300)
    private String receiptFooter;

    @Column(name = "kitchen_ticket_show_price", nullable = false)
    private boolean kitchenTicketShowPrice;

    @Column(name = "points_enabled", nullable = false)
    private boolean pointsEnabled;

    @Column(name = "points_earn_satang_per_point", nullable = false)
    private int pointsEarnSatangPerPoint = 2500;

    @Column(name = "points_redeem_satang_per_point", nullable = false)
    private int pointsRedeemSatangPerPoint = 100;

    // Design ITER6 §7: the most an EMPLOYEE may take off one bill. 0 = that cap is not used; 0 for both = no
    // special discount by an EMPLOYEE at all. Changed by DS2 (I6-C).
    @Column(name = "employee_discount_max_satang", nullable = false)
    private long employeeDiscountMaxSatang;

    @Column(name = "employee_discount_max_percent", nullable = false)
    private short employeeDiscountMaxPercent;

    protected Company() {}

    // BR-C10: the theme follows the shop type.
    public static Company signUp(String slug, String name, ShopType shopType, String locale) {
        Company c = new Company();
        c.slug = slug;
        c.name = name;
        c.shopType = shopType;
        c.defaultLocale = locale;
        c.themePreset = shopType == ShopType.DINE_IN_TABLE ? ThemePreset.SUNSET : ThemePreset.VENDORA;
        return c;
    }

    public void updateProfile(
            String name, String nameEn, String phone, String address, String taxId, String defaultLocale) {
        this.name = name;
        this.nameEn = nameEn;
        this.phone = phone;
        this.address = address;
        this.taxId = taxId;
        this.defaultLocale = defaultLocale;
    }

    public void changeSlug(String slug, Instant now) {
        this.slug = slug;
        this.slugChangedAt = now;
    }

    public void changeTheme(ThemePreset preset, String primaryHex) {
        this.themePreset = preset;
        this.themePrimaryHex = primaryHex;
    }

    public void setTemporarilyClosed(boolean temporarilyClosed) {
        this.temporarilyClosed = temporarilyClosed;
    }

    public void suspend(String reason) {
        status = CompanyStatus.SUSPENDED;
        suspendedReason = reason;
    }

    public void activate() {
        status = CompanyStatus.ACTIVE;
        suspendedReason = null;
    }

    public void publish(Instant now) {
        published = true;
        if (onboardingCompletedAt == null) {
            onboardingCompletedAt = now;
        }
    }

    public String getSlug() {
        return slug;
    }

    public Instant getSlugChangedAt() {
        return slugChangedAt;
    }

    public String getName() {
        return name;
    }

    public String getNameEn() {
        return nameEn;
    }

    public ShopType getShopType() {
        return shopType;
    }

    public CompanyStatus getStatus() {
        return status;
    }

    public String getSuspendedReason() {
        return suspendedReason;
    }

    public String getPlan() {
        return plan;
    }

    public Instant getTrialEndsAt() {
        return trialEndsAt;
    }

    public boolean isPublished() {
        return published;
    }

    public boolean isTemporarilyClosed() {
        return temporarilyClosed;
    }

    public Instant getOnboardingCompletedAt() {
        return onboardingCompletedAt;
    }

    public Long getLogoImageId() {
        return logoImageId;
    }

    // Returns the replaced image id, or null.
    public Long changeLogo(long imageId) {
        Long old = logoImageId;
        logoImageId = imageId;
        return old;
    }

    public String getPhone() {
        return phone;
    }

    public String getAddress() {
        return address;
    }

    public String getTaxId() {
        return taxId;
    }

    public String getTimezone() {
        return timezone;
    }

    public String getDefaultLocale() {
        return defaultLocale;
    }

    public ThemePreset getThemePreset() {
        return themePreset;
    }

    public String getThemePrimaryHex() {
        return themePrimaryHex;
    }

    public String getQueuePrefix() {
        return queuePrefix;
    }

    public void setQueuePrefix(String queuePrefix) {
        this.queuePrefix = queuePrefix;
    }

    public void setTableOrderRequiresOpenBill(boolean tableOrderRequiresOpenBill) {
        this.tableOrderRequiresOpenBill = tableOrderRequiresOpenBill;
    }

    public boolean isTableOrderRequiresOpenBill() {
        return tableOrderRequiresOpenBill;
    }

    public boolean isNotifyNewOrderEmail() {
        return notifyNewOrderEmail;
    }

    public void setEmployeeCanAdjustStock(boolean employeeCanAdjustStock) {
        this.employeeCanAdjustStock = employeeCanAdjustStock;
    }

    public boolean isEmployeeCanAdjustStock() {
        return employeeCanAdjustStock;
    }

    public void setEmployeeCanViewReports(boolean employeeCanViewReports) {
        this.employeeCanViewReports = employeeCanViewReports;
    }

    public boolean isEmployeeCanViewReports() {
        return employeeCanViewReports;
    }

    // Design ITER5 §4.2 (ST2). Checked by ReceiptSettingsDto and CompanySettingsService before; footer is stripped,
    // null when empty.
    public void changeReceiptSettings(short paperWidth, String footer, boolean kitchenTicketShowPrice) {
        this.receiptPaperWidth = paperWidth;
        this.receiptFooter = footer;
        this.kitchenTicketShowPrice = kitchenTicketShowPrice;
    }

    public short getReceiptPaperWidth() {
        return receiptPaperWidth;
    }

    public String getReceiptFooter() {
        return receiptFooter;
    }

    public boolean isKitchenTicketShowPrice() {
        return kitchenTicketShowPrice;
    }

    // PT2 (design ITER6 §8). The ranges are checked by the DTO and by ck_companies_points_rates.
    public void changePoints(boolean enabled, int earnSatangPerPoint, int redeemSatangPerPoint) {
        this.pointsEnabled = enabled;
        this.pointsEarnSatangPerPoint = earnSatangPerPoint;
        this.pointsRedeemSatangPerPoint = redeemSatangPerPoint;
    }

    // DS2 (design ITER6 §7, §8). The ranges are checked by the DTO and by the CHECKs of V20.
    public void changeEmployeeDiscountCaps(long maxSatang, short maxPercent) {
        this.employeeDiscountMaxSatang = maxSatang;
        this.employeeDiscountMaxPercent = maxPercent;
    }

    public boolean isPointsEnabled() {
        return pointsEnabled;
    }

    public int getPointsEarnSatangPerPoint() {
        return pointsEarnSatangPerPoint;
    }

    public int getPointsRedeemSatangPerPoint() {
        return pointsRedeemSatangPerPoint;
    }

    public long getEmployeeDiscountMaxSatang() {
        return employeeDiscountMaxSatang;
    }

    public short getEmployeeDiscountMaxPercent() {
        return employeeDiscountMaxPercent;
    }
}
