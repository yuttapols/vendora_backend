package com.vendora.ordering.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimitService;
import com.vendora.ordering.dto.RedeemInfo;
import com.vendora.ordering.dto.RedeemResult;
import com.vendora.ordering.entity.Bill;
import com.vendora.ordering.model.OrderActor;
import com.vendora.ordering.repository.BillRepository;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// CP2-CP4 (design ITER6 §5.3, §11): a signed-in member redeems points on a bill they hold the link of, or takes
// them back. The bill is found by its token within the current shop (BillAccess.requireId: a token of another shop
// is a 404); the member must be the member of the bill (ER-005-012), or the bill has none yet and becomes theirs.
// customerId is the subject of the member's token.
@Service
public class CustomerBillPoints {

    private static final Logger log = LoggerFactory.getLogger(CustomerBillPoints.class);

    private final BillAccess access;
    private final BillRepository bills;
    private final BillPoints points;
    private final BillDiscounts discounts;
    private final RateLimitService rateLimits;
    private final Clock clock;

    public CustomerBillPoints(
            BillAccess access,
            BillRepository bills,
            BillPoints points,
            BillDiscounts discounts,
            RateLimitService rateLimits,
            Clock clock) {
        this.access = access;
        this.bills = bills;
        this.points = points;
        this.discounts = discounts;
        this.rateLimits = rateLimits;
        this.clock = clock;
    }

    // CP2.
    @Transactional(readOnly = true)
    public RedeemInfo info(long companyId, long customerId, String billToken) {
        long billId = access.requireId(companyId, billToken);
        Bill bill = bills.findRow(billId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return points.info(companyId, bill, customerId);
    }

    // CP3.
    @Transactional
    public RedeemResult redeem(long companyId, long customerId, String billToken, int howMany) {
        long billId = access.requireId(companyId, billToken);
        rateLimits.consume(RateLimitRule.POINTS_REDEEM, key(companyId, customerId));
        Bill bill = lock(billId);
        points.redeem(companyId, bill, customerId, howMany);
        discounts.refresh(companyId, bill, clock.instant(), BillDiscounts.Cause.POINTS_CHANGED);
        log.info("Member {} redeemed {} points on bill {}", customerId, howMany, billId);
        return result(companyId, bill, customerId);
    }

    // CP4. Nothing redeemed: 200 and nothing changes.
    @Transactional
    public RedeemResult remove(long companyId, long customerId, String billToken) {
        long billId = access.requireId(companyId, billToken);
        rateLimits.consume(RateLimitRule.POINTS_REDEEM, key(companyId, customerId));
        Bill bill = lock(billId);
        if (bill.getCustomerId() != null && bill.getCustomerId() != customerId) {
            throw new BusinessException(ErrorCode.BILL_MEMBER_MISMATCH);
        }
        if (points.remove(companyId, bill, "removed by member") > 0) {
            discounts.refresh(companyId, bill, clock.instant(), BillDiscounts.Cause.POINTS_CHANGED);
            log.info("Member {} took the points off bill {}", customerId, billId);
        }
        return result(companyId, bill, customerId);
    }

    private Bill lock(long billId) {
        return bills.lock(billId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    // Flushed first, so a constraint fails inside the request; then read from the same managed row.
    private RedeemResult result(long companyId, Bill bill, long customerId) {
        bills.flush();
        return new RedeemResult(
                access.view(companyId, bill.getId(), new OrderActor(customerId, null)),
                points.info(companyId, bill, customerId));
    }

    private static String key(long companyId, long customerId) {
        return companyId + ":" + customerId;
    }
}
