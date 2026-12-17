package com.vendora.ordering.service;

import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.company.dto.DiscountSettingsDto;
import com.vendora.company.service.CompanySettingsService;
import com.vendora.loyalty.model.Member;
import com.vendora.loyalty.service.MemberLookup;
import com.vendora.ordering.entity.Bill;
import com.vendora.ordering.model.ManualDiscountType;
import com.vendora.ordering.repository.BillRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// BL1-BL4 (design ITER6 §6.2, §7, §5.4): what the staff changes on a bill before it is paid. Each locks the bill,
// checks the version the staff saw and that the bill is OPEN and UNPAID (ER-004-004, ER-004-005 while a payment
// is PENDING), then lets BillDiscounts work out the total, publish BILL_UPDATED and close a bill of 0. The bill is
// found through the repository, which @TenantId scopes to the current shop: a bill of another shop is a 404. Staff
// never redeem points for a member; BL4 only gives redeemed points back.
@Service
@Transactional
public class StaffBillDiscounts {

    private static final Logger log = LoggerFactory.getLogger(StaffBillDiscounts.class);
    private static final String EMPLOYEE = "EMPLOYEE";
    private static final long MAX_AMOUNT = 100_000_000L;

    private final BillRepository bills;
    private final BillDiscounts discounts;
    private final BillPoints points;
    private final MemberLookup members;
    private final CompanySettingsService settings;
    private final AuditLogService audit;
    private final Clock clock;

    public StaffBillDiscounts(
            BillRepository bills,
            BillDiscounts discounts,
            BillPoints points,
            MemberLookup members,
            CompanySettingsService settings,
            AuditLogService audit,
            Clock clock) {
        this.bills = bills;
        this.discounts = discounts;
        this.points = points;
        this.members = members;
        this.settings = settings;
        this.audit = audit;
        this.clock = clock;
    }

    // BL1: attach, change or (null) remove the member. The member must be of this shop (404) and ACTIVE. Points
    // already redeemed stay with their member: give them back first (BL4), or the change is ER-005-008.
    public void changeMember(long companyId, CurrentPrincipal staff, long billId, Long customerId, int version) {
        Bill bill = lock(billId, version);
        if (customerId != null) {
            Member member =
                    members.member(companyId, customerId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
            if (!member.active()) {
                throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE);
            }
        }
        Long from = bill.getCustomerId();
        if (Objects.equals(from, customerId)) {
            return;
        }
        if (bill.getPointsRedeemed() > 0) {
            throw new BusinessException(ErrorCode.POINTS_ALREADY_REDEEMED);
        }
        bill.changeCustomer(customerId);
        discounts.refresh(companyId, bill, clock.instant(), BillDiscounts.Cause.MEMBER_CHANGED, staff.id());
        // Ids only: no phone or email in the audit (design §13).
        Map<String, Object> detail = new HashMap<>();
        detail.put("billId", billId);
        detail.put("from", from);
        detail.put("to", customerId);
        audit.record(AuditAction.BILL_MEMBER_CHANGED, companyId, "BILL", billId, detail);
        log.info("Member of bill {} changed by user {}", billId, staff.id());
        bills.flush();
    }

    // BL2 (§7): one special discount per bill, replacing the one before. An EMPLOYEE is held to the owner's caps,
    // checked here only (a later change of the bill works the amount out again without them).
    public void setManualDiscount(
            long companyId,
            CurrentPrincipal staff,
            long billId,
            ManualDiscountType type,
            long value,
            String reason,
            int version) {
        requireValue(type, value);
        Bill bill = lock(billId, version);
        long afterPromo = bill.getSubtotalSatang() - bill.getPromoDiscountSatang();
        long amount = BillDiscounts.manual(type, value, afterPromo);
        // An AMOUNT above what is left is refused rather than cut; and the points already on the bill must still fit.
        if ((type == ManualDiscountType.AMOUNT && value > afterPromo)
                || amount > afterPromo - bill.getPointsDiscountSatang()) {
            throw new BusinessException(ErrorCode.DISCOUNT_EXCEEDS_BILL);
        }
        if (EMPLOYEE.equals(staff.role())) {
            requireWithinCap(companyId, type, value, amount, afterPromo);
        }
        Instant now = clock.instant();
        bill.setManualDiscount(type, value, reason, staff.id(), now);
        discounts.refresh(companyId, bill, now, BillDiscounts.Cause.MANUAL_CHANGED, staff.id());
        audit.record(
                AuditAction.MANUAL_DISCOUNT_SET,
                companyId,
                "BILL",
                billId,
                Map.of(
                        "billId",
                        billId,
                        "type",
                        type.name(),
                        "value",
                        value,
                        "amountSatang",
                        amount,
                        "reason",
                        reason,
                        "role",
                        staff.role()));
        log.info("Special discount {} {} on bill {} by user {}", type, value, billId, staff.id());
        bills.flush();
    }

    // BL3. An employee may remove the owner's discount too: it only raises the total. None: nothing changes.
    public void removeManualDiscount(long companyId, CurrentPrincipal staff, long billId, int version) {
        Bill bill = lock(billId, version);
        if (bill.getManualDiscountType() == null) {
            return;
        }
        long amount = bill.getManualDiscountSatang();
        bill.clearManualDiscount();
        discounts.refresh(companyId, bill, clock.instant(), BillDiscounts.Cause.MANUAL_CHANGED, staff.id());
        audit.record(
                AuditAction.MANUAL_DISCOUNT_REMOVED,
                companyId,
                "BILL",
                billId,
                Map.of("billId", billId, "amountSatang", amount));
        log.info("Special discount removed from bill {} by user {}", billId, staff.id());
        bills.flush();
    }

    // BL4 (§5.4): the redeemed points go back to the member of the bill. None: nothing changes.
    public void removePoints(long companyId, CurrentPrincipal staff, long billId, int version) {
        Bill bill = lock(billId, version);
        Long customerId = bill.getCustomerId();
        int returned = points.remove(companyId, bill, "removed by staff");
        if (returned == 0) {
            return;
        }
        discounts.refresh(companyId, bill, clock.instant(), BillDiscounts.Cause.POINTS_CHANGED, staff.id());
        audit.record(
                AuditAction.POINTS_REDEMPTION_REMOVED,
                companyId,
                "BILL",
                billId,
                Map.of("billId", billId, "customerId", customerId, "points", returned));
        log.info("{} redeemed points of bill {} given back by user {}", returned, billId, staff.id());
        bills.flush();
    }

    private Bill lock(long billId, int version) {
        Bill bill = bills.lock(billId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        BillRules.requireVersion(bill, version);
        BillRules.requireChangeable(bill);
        return bill;
    }

    // §7 step 2. The DTO has checked 1..100,000,000; a percent is 1..100.
    private static void requireValue(ManualDiscountType type, long value) {
        if (value < 1 || value > MAX_AMOUNT) {
            throw new InvalidFieldsException(List.of(new InvalidField("value", "Range", "validation.max")));
        }
        if (type == ManualDiscountType.PERCENT && value > 100) {
            throw new InvalidFieldsException(
                    List.of(new InvalidField("value", "Range", "validation.discount.percent")));
        }
    }

    // §7 step 4: a cap of 0 is not used, and 0 for both means no special discount by an employee at all. Every cap
    // above 0 must hold.
    private void requireWithinCap(long companyId, ManualDiscountType type, long value, long amount, long afterPromo) {
        DiscountSettingsDto caps = settings.discountSettings(companyId);
        long maxSatang = caps.employeeMaxSatang();
        int maxPercent = caps.employeeMaxPercent();
        boolean over = maxSatang == 0 && maxPercent == 0;
        if (maxSatang > 0 && amount > maxSatang) {
            over = true;
        }
        if (maxPercent > 0
                && (amount > Math.multiplyExact(afterPromo, maxPercent) / 100
                        || (type == ManualDiscountType.PERCENT && value > maxPercent))) {
            over = true;
        }
        if (over) {
            throw new BusinessException(
                    ErrorCode.DISCOUNT_OVER_CAP, Map.of("maxSatang", maxSatang, "maxPercent", maxPercent));
        }
    }
}
