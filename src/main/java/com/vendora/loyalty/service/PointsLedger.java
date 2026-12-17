package com.vendora.loyalty.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.loyalty.entity.PointTransaction;
import com.vendora.loyalty.model.PointType;
import com.vendora.loyalty.model.PointsSettings;
import com.vendora.loyalty.repository.PointTransactionRepository;
import com.vendora.loyalty.repository.PointsQueries;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// The points of members (design ITER6 §4, §5, BR-PT1-6). Every method runs in the caller's transaction, which already
// holds the lock on the bill (and the payment): points move together with the money or not at all. Never
// REQUIRES_NEW and never swallows an error. The customer row is locked here, before the sales ledger's advisory
// lock (lock order of design §4.3). Each change of a balance writes one row of point_transactions with the balance
// after it; a change of 0 points writes nothing (points <> 0).
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class PointsLedger {

    private static final Logger log = LoggerFactory.getLogger(PointsLedger.class);
    private static final int MAX_REF_LABEL = 40;
    private static final int MAX_NOTE = 200;

    // The points one payment earned and what a void took back of them. shortBy > 0: the member had spent them.
    public record TakeBack(Long customerId, int earned, int takenBack, int shortBy) {

        static final TakeBack NONE = new TakeBack(null, 0, 0, 0);
    }

    private final PointsQueries queries;
    private final PointTransactionRepository transactions;
    private final PointsSettingsReader settings;
    private final Clock clock;

    public PointsLedger(
            PointsQueries queries,
            PointTransactionRepository transactions,
            PointsSettingsReader settings,
            Clock clock) {
        this.queries = queries;
        this.transactions = transactions;
        this.settings = settings;
        this.clock = clock;
    }

    // Design §5.1 step 6. The caller has checked the bill, the rate and that points > 0. Returns the balance after.
    public int redeem(long companyId, long customerId, long billId, String refLabel, int points) {
        Taken taken = take(companyId, customerId, points);
        record(taken, billId, refLabel);
        return taken.balanceAfter();
    }

    // Points taken off a member for a bill whose REDEEM row is not written yet: see take().
    public record Taken(long customerId, int points, int balanceAfter) {}

    // The first half of redeem, for the Type A checkout (design §4.3): the member's row is changed (and locked) before
    // the queue counter, but the queue number, which the REDEEM row shows the member, exists only after it. The
    // caller must call record() in the same transaction; a rollback undoes both. ER-005-006 when the balance is too
    // low or the member is not ACTIVE.
    public Taken take(long companyId, long customerId, int points) {
        requirePositive(points);
        int balance = queries.takeFromActive(companyId, customerId, points)
                .orElseThrow(() -> new BusinessException(ErrorCode.INSUFFICIENT_POINTS));
        return new Taken(customerId, points, balance);
    }

    // The second half of redeem: the REDEEM row of points taken by take().
    public void record(Taken taken, long billId, String refLabel) {
        write(
                taken.customerId(),
                billId,
                null,
                PointType.REDEEM,
                -taken.points(),
                taken.balanceAfter(),
                null,
                refLabel,
                null);
        log.info("Member {} redeemed {} points on bill {}", taken.customerId(), taken.points(), billId);
    }

    // Points redeemed on a bill go back to the member (design §5.4, §4.5): removed before paying, more than what is
    // left of the bill, or the bill voided. Whatever the status of the account. Returns the balance after.
    public int returnRedeemed(long companyId, long customerId, long billId, String refLabel, int points, String note) {
        requirePositive(points);
        int balance = queries.change(companyId, customerId, points)
                .orElseThrow(
                        () -> new IllegalStateException("Member " + customerId + " of bill " + billId + " not found"));
        write(customerId, billId, null, PointType.REVERSAL, points, balance, note, refLabel, null);
        log.info("{} points returned to member {} from bill {}", points, customerId, billId);
        return balance;
    }

    // Design §4.1 step 3: points for a payment that has just become PAID, at the rate of now (BR-PT2, BR-PT6).
    // Returns the points earned; 0 (and no row) when the bill has no member, the shop has points off, the member is
    // DISABLED or the total is below one point. uq_points_earn_per_payment stops a second EARN of the payment.
    public int earn(long companyId, Long customerId, long billId, long paymentId, String refLabel, long totalSatang) {
        if (customerId == null || totalSatang <= 0) {
            return 0;
        }
        PointsSettings rates = settings.read(companyId);
        if (!rates.enabled()) {
            return 0;
        }
        int points = Math.toIntExact(totalSatang / rates.earnSatangPerPoint());
        if (points == 0) {
            return 0;
        }
        Optional<Integer> balance = queries.addToActive(companyId, customerId, points);
        if (balance.isEmpty()) {
            log.info("Member {} of bill {} is not active; no points earned", customerId, billId);
            return 0;
        }
        write(customerId, billId, paymentId, PointType.EARN, points, balance.get(), null, refLabel, null);
        log.info("Member {} earned {} points with payment {}", customerId, points, paymentId);
        return points;
    }

    // Design §4.2 step 2 (BR-PT4): a voided payment takes back the points it earned, never more than the member has.
    // Short: what is left is taken as ADJUST with a note and the balance ends at 0. Points redeemed on the bill stay
    // with the bill (G1). uq_points_takeback_per_payment stops a second take-back of the payment.
    public TakeBack takeBackEarned(long companyId, long paymentId) {
        PointTransaction earn = transactions.findEarnOfPayment(paymentId).orElse(null);
        if (earn == null) {
            return TakeBack.NONE;
        }
        long customerId = earn.getCustomerId();
        int earned = earn.getPoints();
        int balance = queries.lock(companyId, customerId)
                .orElseThrow(() ->
                        new IllegalStateException("Member " + customerId + " of payment " + paymentId + " not found"))
                .balance();
        int taken = Math.min(earned, balance);
        int shortBy = earned - taken;
        if (taken > 0) {
            int after = queries.change(companyId, customerId, -taken).orElseThrow();
            if (shortBy == 0) {
                write(
                        customerId,
                        earn.getBillId(),
                        paymentId,
                        PointType.REVERSAL,
                        -taken,
                        after,
                        null,
                        earn.getRefLabel(),
                        null);
            } else {
                write(
                        customerId,
                        earn.getBillId(),
                        paymentId,
                        PointType.ADJUST,
                        -taken,
                        after,
                        "reversal short by " + shortBy,
                        earn.getRefLabel(),
                        null);
            }
        }
        log.info("Payment {} voided: {} of {} points taken back from member {}", paymentId, taken, earned, customerId);
        return new TakeBack(customerId, earned, taken, shortBy);
    }

    // CU4 (design §9.1): the shop owner adds or takes points by hand, with a note the member sees. Not below 0
    // (ER-005-006). Returns the balance after.
    public int adjust(long companyId, long customerId, int points, String note, long staffId) {
        if (points == 0) {
            throw new IllegalArgumentException("points must not be 0");
        }
        int balance = queries.lock(companyId, customerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND))
                .balance();
        if ((long) balance + points < 0) {
            throw new BusinessException(ErrorCode.INSUFFICIENT_POINTS);
        }
        int after = queries.change(companyId, customerId, points).orElseThrow();
        write(customerId, null, null, PointType.ADJUST, points, after, note, null, staffId);
        log.info("Points of member {} adjusted by {} by user {}", customerId, points, staffId);
        return after;
    }

    private void write(
            long customerId,
            Long billId,
            Long paymentId,
            PointType type,
            int points,
            int balanceAfter,
            String note,
            String refLabel,
            Long staffId) {
        Instant now = clock.instant();
        transactions.save(PointTransaction.of(
                customerId,
                billId,
                paymentId,
                type,
                points,
                balanceAfter,
                cut(note, MAX_NOTE),
                cut(refLabel, MAX_REF_LABEL),
                staffId,
                now));
    }

    private static void requirePositive(int points) {
        if (points <= 0) {
            throw new IllegalArgumentException("points must be > 0");
        }
    }

    // By code points, so a Thai or emoji name is not cut in the middle of a character.
    private static String cut(String text, int max) {
        if (text == null || text.codePointCount(0, text.length()) <= max) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, max));
    }
}
