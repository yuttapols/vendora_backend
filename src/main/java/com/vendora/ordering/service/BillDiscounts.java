package com.vendora.ordering.service;

import com.vendora.common.realtime.BillEvent;
import com.vendora.common.realtime.BillEvents;
import com.vendora.loyalty.service.PointsLedger;
import com.vendora.ordering.entity.Bill;
import com.vendora.ordering.model.BillPaymentStatus;
import com.vendora.ordering.model.ManualDiscountType;
import com.vendora.ordering.model.OrderChannel;
import com.vendora.ordering.repository.OrderRepository;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Design ITER6 §3.3: the one place that writes the discount and the total of a bill, from one formula (§3.2):
// promotion, then the special discount, then the points on what is left. Called in the transaction that holds the
// lock on the bill, after every change that moves the total. Never called when a payment is created or a bill is
// read: the amount a customer transfers must equal the total (BR-PM2).
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class BillDiscounts {

    private static final Logger log = LoggerFactory.getLogger(BillDiscounts.class);

    public enum Cause {
        ROUND_ADDED,
        ORDER_CANCELLED,
        BILL_REQUESTED,
        MEMBER_CHANGED,
        MANUAL_CHANGED,
        POINTS_CHANGED,
        PROMO_CODE_CHANGED;

        // The action itself changed what the customer sees on the bill, so BILL_UPDATED goes out even when the
        // total ends up the same. The caller does not publish BILL_UPDATED again.
        boolean changesBill() {
            return this == MEMBER_CHANGED
                    || this == MANUAL_CHANGED
                    || this == POINTS_CHANGED
                    || this == PROMO_CODE_CHANGED;
        }
    }

    private final PointsLedger points;
    private final BillPayments payments;
    private final OrderRepository orders;
    private final OrderViews views;
    private final BillEvents events;

    public BillDiscounts(
            PointsLedger points, BillPayments payments, OrderRepository orders, OrderViews views, BillEvents events) {
        this.points = points;
        this.payments = payments;
        this.orders = orders;
        this.views = views;
        this.events = events;
    }

    // An action with no staff behind it (a customer, or the system).
    public boolean refresh(long companyId, Bill bill, Instant now, Cause cause) {
        return refresh(companyId, bill, now, cause, null);
    }

    // Steps of design §3.3. Returns true when the bill was closed with a total of 0 (§4.4). now: for the promotion
    // windows of phase 2. staffIdOrNull: the staff whose action this is, recorded on a payment NONE.
    public boolean refresh(long companyId, Bill bill, Instant now, Cause cause, Long staffIdOrNull) {
        long promoBefore = bill.getPromoDiscountSatang();
        long manualBefore = bill.getManualDiscountSatang();
        long pointsBefore = bill.getPointsDiscountSatang();

        apply(companyId, bill);
        // 5. A signal only; clients load the bill again.
        boolean partsChanged = bill.getPromoDiscountSatang() != promoBefore
                || bill.getManualDiscountSatang() != manualBefore
                || bill.getPointsDiscountSatang() != pointsBefore;
        if (partsChanged || cause.changesBill()) {
            events.publishAfterCommit(companyId, bill.getId(), BillEvent.Type.BILL_UPDATED);
        }
        // 6. A bill whose total is now 0 closes itself.
        return closeIfZero(companyId, bill, staffIdOrNull);
    }

    // Steps 1-4 of refresh only: no event and never closes the bill. For the Type A checkout after points are
    // redeemed and before the order exists (design ITER6 §4.3), so the row keeps total = subtotal - discount if
    // anything flushes before the refresh at the end of place.
    public void apply(long companyId, Bill bill) {
        // 1. Phase 1 has no promotion. Phase 2 (I6-D) asks the promotion module here.
        long promo = 0;
        long afterPromo = bill.getSubtotalSatang() - promo;
        // 2. The special discount again, from what the staff typed.
        long manual = manual(bill, afterPromo);
        long afterManual = afterPromo - manual;
        // 3. Points worth more than what is left go back whole (design §5.4); the customer may redeem again.
        int returned = bill.getPointsDiscountSatang() > afterManual ? bill.clearPoints() : 0;
        // 4. Discount and total in one write. Done before the ledger runs, so whatever flushes next sees a row that
        // keeps total = subtotal - discount.
        bill.applyDiscounts(promo, manual, bill.getPointsDiscountSatang());
        if (returned > 0) {
            points.returnRedeemed(companyId, member(bill), bill.getId(), refLabel(bill), returned, "bill changed");
            log.info("Points of bill {} returned: the bill went below their value", bill.getId());
        }
    }

    // Design §4.4: closes the bill with a payment NONE when it has something on it and nothing to pay. A table bill
    // only once the bill was asked for: before that the table may still order more rounds. Returns true when closed.
    public boolean closeIfZero(long companyId, Bill bill, Long staffIdOrNull) {
        boolean zero = bill.isOpen()
                && bill.getPaymentStatus() == BillPaymentStatus.UNPAID
                && bill.getSubtotalSatang() > 0
                && bill.getTotalSatang() == 0;
        boolean due = bill.getBillType() == OrderChannel.QUEUE || bill.getBillRequestedAt() != null;
        if (!zero || !due) {
            return false;
        }
        payments.closeZero(companyId, bill.getId(), staffIdOrNull);
        log.info("Bill {} closed with a total of 0", bill.getId());
        return true;
    }

    // Design §4.5: a bill voided (or a Type A order cancelled) before it is paid gives its redeemed points back,
    // including points left on the bill by a voided payment (G1). Call before Bill.cancel.
    public void returnPointsOfVoidedBill(long companyId, Bill bill) {
        if (bill.getPointsRedeemed() == 0) {
            return;
        }
        int redeemed = bill.clearPoints();
        bill.applyDiscounts(bill.getPromoDiscountSatang(), bill.getManualDiscountSatang(), 0);
        points.returnRedeemed(companyId, member(bill), bill.getId(), refLabel(bill), redeemed, "bill voided");
        log.info("Points of voided bill {} returned", bill.getId());
    }

    // What the points ledger shows the member instead of the bill (design §1): the queue number or the table name.
    public String refLabel(Bill bill) {
        return bill.getBillType() == OrderChannel.QUEUE
                ? orders.queueNoOfBill(bill.getId())
                : views.tableName(bill.getTableId());
    }

    // Design §3.2: AMOUNT is cut to what is left; PERCENT is rounded down to the satang (BR-PR4).
    private static long manual(Bill bill, long afterPromo) {
        ManualDiscountType type = bill.getManualDiscountType();
        return type == null ? 0 : manual(type, bill.getManualDiscountValue(), afterPromo);
    }

    // The same formula for a special discount about to be given (design §7 step 3).
    static long manual(ManualDiscountType type, long value, long afterPromo) {
        if (afterPromo <= 0) {
            return 0;
        }
        return switch (type) {
            case AMOUNT -> Math.min(value, afterPromo);
            case PERCENT -> Math.multiplyExact(afterPromo, value) / 100;
        };
    }

    // Points are redeemed only by the member of the bill, and the member cannot change while points are on it
    // (design §5.1 step 3, §6.2 step 3).
    private static long member(Bill bill) {
        if (bill.getCustomerId() == null) {
            throw new IllegalStateException("Bill " + bill.getId() + " has redeemed points but no member");
        }
        return bill.getCustomerId();
    }
}
