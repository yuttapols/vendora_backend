package com.vendora.ordering.entity;

import com.vendora.common.persistence.TenantScopedEntity;
import com.vendora.ordering.model.BillPaymentStatus;
import com.vendora.ordering.model.BillStatus;
import com.vendora.ordering.model.ManualDiscountType;
import com.vendora.ordering.model.OrderActor;
import com.vendora.ordering.model.OrderChannel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

// Change it only after BillRepository.lock: the bill is the lock of its orders and payments (design ITER3 §4.1).
// The money columns (design ITER6 §3): discount = promo + manual + points and total = subtotal - discount, both set
// together by applyDiscounts, which only BillDiscounts calls (ck_bills_discount_split).
@Entity
@Table(name = "bills")
public class Bill extends TenantScopedEntity {

    @Column(name = "public_token", nullable = false, updatable = false, length = 32)
    private String publicToken;

    @Enumerated(EnumType.STRING)
    @Column(name = "bill_type", nullable = false, updatable = false, length = 10)
    private OrderChannel billType;

    @Column(name = "table_id", updatable = false)
    private Long tableId;

    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "guest_id")
    private UUID guestId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private BillStatus status = BillStatus.OPEN;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 10)
    private BillPaymentStatus paymentStatus = BillPaymentStatus.UNPAID;

    @Column(name = "preferred_payment_method", length = 15)
    private String preferredPaymentMethod;

    @Column(name = "subtotal_satang", nullable = false)
    private long subtotalSatang;

    @Column(name = "points_redeemed", nullable = false)
    private int pointsRedeemed;

    @Column(name = "discount_satang", nullable = false)
    private long discountSatang;

    @Column(name = "promo_discount_satang", nullable = false)
    private long promoDiscountSatang;

    // Phase 2 (design-promotions): the promotion as it was when applied. JSON object or null.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "promo_snapshot")
    private String promoSnapshot;

    @Column(name = "manual_discount_satang", nullable = false)
    private long manualDiscountSatang;

    // What the staff typed (design ITER6 §7), kept to compute the discount again when the bill changes. Either all
    // five are set or none (ck_bills_manual).
    @Enumerated(EnumType.STRING)
    @Column(name = "manual_discount_type", length = 7)
    private ManualDiscountType manualDiscountType;

    // AMOUNT: satang; PERCENT: 1-100.
    @Column(name = "manual_discount_value")
    private Long manualDiscountValue;

    // Shop-internal text: never on a receipt or a customer page (design ITER6 §7).
    @Column(name = "manual_discount_reason", length = 200)
    private String manualDiscountReason;

    @Column(name = "manual_discount_by_user_id")
    private Long manualDiscountByUserId;

    @Column(name = "manual_discount_at")
    private Instant manualDiscountAt;

    // The value of points_redeemed at the rate when they were redeemed; a new rate does not change an open bill.
    @Column(name = "points_discount_satang", nullable = false)
    private long pointsDiscountSatang;

    @Column(name = "total_satang", nullable = false)
    private long totalSatang;

    @Column(name = "bill_requested_at")
    private Instant billRequestedAt;

    @Column(name = "opened_by_user_id", updatable = false)
    private Long openedByUserId;

    @Column(name = "opened_at", nullable = false, updatable = false)
    private Instant openedAt;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "void_reason", length = 200)
    private String voidReason;

    protected Bill() {}

    public static Bill forQueue(
            String publicToken, OrderActor owner, String preferredPaymentMethod, long subtotalSatang, Instant now) {
        Bill b = open(publicToken, OrderChannel.QUEUE, now);
        b.customerId = owner.customerId();
        b.guestId = owner.guestIdToStore();
        b.preferredPaymentMethod = preferredPaymentMethod;
        b.changeSubtotal(subtotalSatang);
        // No discount yet; QueueOrderService runs BillDiscounts.refresh once the bill and its order exist.
        b.applyDiscounts(0, 0, 0);
        return b;
    }

    // openedBy is null when the first order of a customer opens the table.
    public static Bill forTable(String publicToken, long tableId, Long openedBy, Instant now) {
        Bill b = open(publicToken, OrderChannel.TABLE, now);
        b.tableId = tableId;
        b.openedByUserId = openedBy;
        return b;
    }

    private static Bill open(String publicToken, OrderChannel type, Instant now) {
        Bill b = new Bill();
        b.publicToken = publicToken;
        b.billType = type;
        b.openedAt = now;
        return b;
    }

    // Always the fresh sum of the orders that are not cancelled, never a running total. Leaves discount and total
    // as they were (design ITER6 §3.3): the caller must call BillDiscounts.refresh right after, before anything is
    // flushed, or the row breaks total = subtotal - discount.
    public void changeSubtotal(long subtotalSatang) {
        this.subtotalSatang = subtotalSatang;
    }

    // Design ITER6 §3.3 step 4: the three parts, the discount and the total in one write. Only BillDiscounts calls
    // it, with parts it computed from the bill under its lock.
    public void applyDiscounts(long promoSatang, long manualSatang, long pointsSatang) {
        if (promoSatang < 0 || manualSatang < 0 || pointsSatang < 0) {
            throw new IllegalArgumentException("A discount part is negative");
        }
        if ((pointsSatang == 0) != (pointsRedeemed == 0)) {
            throw new IllegalStateException("Points discount " + pointsSatang + " with " + pointsRedeemed + " points");
        }
        long discount = Math.addExact(Math.addExact(promoSatang, manualSatang), pointsSatang);
        if (discount > subtotalSatang) {
            throw new IllegalStateException("Discount " + discount + " is more than the subtotal " + subtotalSatang);
        }
        this.promoDiscountSatang = promoSatang;
        this.manualDiscountSatang = manualSatang;
        this.pointsDiscountSatang = pointsSatang;
        this.discountSatang = discount;
        this.totalSatang = subtotalSatang - discount;
    }

    // Design ITER6 §5.1 step 7. The value is points x the rate of now; the caller runs BillDiscounts.refresh next.
    public void redeemPoints(int points, long valueSatang) {
        if (points <= 0 || valueSatang <= 0) {
            throw new IllegalArgumentException("Points and their value must be > 0");
        }
        this.pointsRedeemed = points;
        this.pointsDiscountSatang = valueSatang;
    }

    // Takes the redeemed points off the bill; the caller gives them back through PointsLedger.returnRedeemed and
    // then applies the discounts again. Returns the points that were on the bill.
    public int clearPoints() {
        int points = pointsRedeemed;
        this.pointsRedeemed = 0;
        this.pointsDiscountSatang = 0;
        return points;
    }

    // Design ITER6 §7 step 5: replaces the special discount of the bill. The caller runs BillDiscounts.refresh next.
    public void setManualDiscount(ManualDiscountType type, long value, String reason, long byUserId, Instant now) {
        this.manualDiscountType = type;
        this.manualDiscountValue = value;
        this.manualDiscountReason = reason;
        this.manualDiscountByUserId = byUserId;
        this.manualDiscountAt = now;
    }

    // The caller runs BillDiscounts.refresh next.
    public void clearManualDiscount() {
        this.manualDiscountType = null;
        this.manualDiscountValue = null;
        this.manualDiscountReason = null;
        this.manualDiscountByUserId = null;
        this.manualDiscountAt = null;
    }

    // BL1 (design ITER6 §6.2): attach, change or remove the member. null removes.
    public void changeCustomer(Long customerId) {
        this.customerId = customerId;
    }

    // BR-TB4: the first member who orders at the table collects the points of the bill.
    public void claim(OrderActor actor) {
        if (customerId == null) {
            customerId = actor.customerId();
        }
    }

    public void cancel(String reason, Instant now) {
        status = BillStatus.VOID;
        voidReason = reason;
        closedAt = now;
    }

    public void paymentSubmitted() {
        paymentStatus = BillPaymentStatus.PENDING;
    }

    public void paymentRejected() {
        paymentStatus = BillPaymentStatus.UNPAID;
    }

    // BR-PM5: a confirmed payment closes the bill of either type, even with orders still in the kitchen.
    public void paid(Instant now) {
        paymentStatus = BillPaymentStatus.PAID;
        status = BillStatus.CLOSED;
        paidAt = now;
        closedAt = now;
    }

    // BR-PM7: a voided payment opens the bill again, to be paid once more or voided.
    public void reopen() {
        status = BillStatus.OPEN;
        paymentStatus = BillPaymentStatus.UNPAID;
        paidAt = null;
        closedAt = null;
    }

    public void requestBill(String preferredPaymentMethod, Instant now) {
        if (billRequestedAt == null) {
            billRequestedAt = now;
        }
        if (preferredPaymentMethod != null) {
            this.preferredPaymentMethod = preferredPaymentMethod;
        }
    }

    public boolean isOpen() {
        return status == BillStatus.OPEN;
    }

    public String getPublicToken() {
        return publicToken;
    }

    public OrderChannel getBillType() {
        return billType;
    }

    public Long getTableId() {
        return tableId;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public UUID getGuestId() {
        return guestId;
    }

    public BillStatus getStatus() {
        return status;
    }

    public BillPaymentStatus getPaymentStatus() {
        return paymentStatus;
    }

    public String getPreferredPaymentMethod() {
        return preferredPaymentMethod;
    }

    public long getSubtotalSatang() {
        return subtotalSatang;
    }

    public int getPointsRedeemed() {
        return pointsRedeemed;
    }

    public long getDiscountSatang() {
        return discountSatang;
    }

    public long getTotalSatang() {
        return totalSatang;
    }

    public long getPromoDiscountSatang() {
        return promoDiscountSatang;
    }

    public String getPromoSnapshot() {
        return promoSnapshot;
    }

    public long getManualDiscountSatang() {
        return manualDiscountSatang;
    }

    public ManualDiscountType getManualDiscountType() {
        return manualDiscountType;
    }

    public Long getManualDiscountValue() {
        return manualDiscountValue;
    }

    public String getManualDiscountReason() {
        return manualDiscountReason;
    }

    public Long getManualDiscountByUserId() {
        return manualDiscountByUserId;
    }

    public Instant getManualDiscountAt() {
        return manualDiscountAt;
    }

    public long getPointsDiscountSatang() {
        return pointsDiscountSatang;
    }

    public Instant getBillRequestedAt() {
        return billRequestedAt;
    }

    public Instant getOpenedAt() {
        return openedAt;
    }

    public Instant getPaidAt() {
        return paidAt;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public String getVoidReason() {
        return voidReason;
    }
}
