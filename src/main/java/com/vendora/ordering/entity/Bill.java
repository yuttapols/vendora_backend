package com.vendora.ordering.entity;

import com.vendora.common.persistence.TenantScopedEntity;
import com.vendora.ordering.model.BillPaymentStatus;
import com.vendora.ordering.model.BillStatus;
import com.vendora.ordering.model.OrderActor;
import com.vendora.ordering.model.OrderChannel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

// Change it only after BillRepository.lock: the bill is the lock of its orders and payments (design ITER3 §4.1).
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

    // Always the fresh sum of the orders that are not cancelled, never a running total.
    public void changeSubtotal(long subtotalSatang) {
        this.subtotalSatang = subtotalSatang;
        this.totalSatang = subtotalSatang - discountSatang;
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
