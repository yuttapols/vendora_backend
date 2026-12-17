package com.vendora.ordering.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.loyalty.model.Member;
import com.vendora.loyalty.model.PointsSettings;
import com.vendora.loyalty.service.MemberLookup;
import com.vendora.loyalty.service.PointsLedger;
import com.vendora.loyalty.service.PointsSettingsReader;
import com.vendora.ordering.dto.RedeemInfo;
import com.vendora.ordering.entity.Bill;
import com.vendora.ordering.model.BillPaymentStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Design ITER6 §5: points on a bill, always on a bill the caller has locked, in the caller's transaction. Only the
// member who is signed in redeems (G0 rule 3): customerId comes from the member's token, never from staff or a
// request body. Every change leaves the row with total = subtotal - discount (BillDiscounts.apply); the caller then
// runs BillDiscounts.refresh(POINTS_CHANGED) for the event and the close of a bill of 0, except at the Type A
// checkout, where place() does it once the order exists.
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class BillPoints {

    static final int MAX_POINTS = 1_000_000;

    private final PointsLedger ledger;
    private final PointsSettingsReader settings;
    private final MemberLookup members;
    private final BillDiscounts discounts;

    public BillPoints(
            PointsLedger ledger, PointsSettingsReader settings, MemberLookup members, BillDiscounts discounts) {
        this.ledger = ledger;
        this.settings = settings;
        this.members = members;
        this.discounts = discounts;
    }

    // CP3 (§5.1, §5.3).
    public void redeem(long companyId, Bill bill, long customerId, int points) {
        long value = check(companyId, bill, customerId, points);
        ledger.redeem(companyId, customerId, bill.getId(), discounts.refLabel(bill), points);
        put(companyId, bill, customerId, points, value);
    }

    // The Type A checkout (§5.2, lock order §4.3): on the bill just inserted, before the queue counter. The REDEEM
    // row needs the queue number, so the caller writes it with recordAtCheckout once the order exists.
    public PointsLedger.Taken takeAtCheckout(long companyId, Bill bill, long customerId, int points) {
        long value = check(companyId, bill, customerId, points);
        PointsLedger.Taken taken = ledger.take(companyId, customerId, points);
        put(companyId, bill, customerId, points, value);
        return taken;
    }

    public void recordAtCheckout(PointsLedger.Taken taken, Bill bill, String queueNo) {
        ledger.record(taken, bill.getId(), queueNo);
    }

    // CP4, BL4 (§5.4): the redeemed points go back to the member of the bill whole. Returns them; 0 when the bill
    // had none, which changes nothing.
    public int remove(long companyId, Bill bill, String note) {
        BillRules.requireChangeable(bill);
        if (bill.getPointsRedeemed() == 0) {
            return 0;
        }
        long customerId = bill.getCustomerId();
        int points = bill.clearPoints();
        discounts.apply(companyId, bill);
        ledger.returnRedeemed(companyId, customerId, bill.getId(), discounts.refLabel(bill), points, note);
        return points;
    }

    // CP2 (§10.3) for the member asking. Says only whether the bill is theirs, someone else's or no one's.
    public RedeemInfo info(long companyId, Bill bill, long customerId) {
        PointsSettings rates = settings.read(companyId);
        Member member =
                members.member(companyId, customerId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        String side = bill.getCustomerId() == null ? "NONE" : bill.getCustomerId() == customerId ? "YOU" : "OTHER";
        long fit = BillRules.afterManual(bill) / rates.redeemSatangPerPoint();
        int max = (int) Math.min(Math.min(member.pointsBalance(), fit), MAX_POINTS);
        boolean can = rates.enabled()
                && member.active()
                && !"OTHER".equals(side)
                && bill.getPointsRedeemed() == 0
                && bill.isOpen()
                && bill.getPaymentStatus() == BillPaymentStatus.UNPAID
                && max >= 1;
        return new RedeemInfo(
                rates.enabled(),
                member.pointsBalance(),
                rates.redeemSatangPerPoint(),
                can ? max : 0,
                bill.getPointsRedeemed(),
                side,
                can);
    }

    // §5.1 steps 1-5, in that order. Returns the worth of the points at the rate of now (BR-PT6).
    private long check(long companyId, Bill bill, long customerId, int points) {
        BillRules.requireChangeable(bill);
        PointsSettings rates = settings.read(companyId);
        if (!rates.enabled()) {
            throw new BusinessException(ErrorCode.POINTS_DISABLED);
        }
        if (bill.getCustomerId() != null && bill.getCustomerId() != customerId) {
            throw new BusinessException(ErrorCode.BILL_MEMBER_MISMATCH);
        }
        if (bill.getPointsRedeemed() > 0) {
            throw new BusinessException(ErrorCode.POINTS_ALREADY_REDEEMED);
        }
        if (points < 1 || points > MAX_POINTS) {
            throw new IllegalArgumentException("points out of range: " + points);
        }
        long value = Math.multiplyExact((long) points, rates.redeemSatangPerPoint());
        if (value > BillRules.afterManual(bill)) {
            throw new BusinessException(ErrorCode.POINTS_EXCEED_BILL);
        }
        return value;
    }

    // §5.1 step 7. A bill with no member yet becomes the redeeming member's (BR-TB4).
    private void put(long companyId, Bill bill, long customerId, int points, long value) {
        if (bill.getCustomerId() == null) {
            bill.changeCustomer(customerId);
        }
        bill.redeemPoints(points, value);
        discounts.apply(companyId, bill);
    }
}
