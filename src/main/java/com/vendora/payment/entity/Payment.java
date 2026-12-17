package com.vendora.payment.entity;

import com.vendora.common.persistence.TenantScopedEntity;
import com.vendora.payment.model.PaymentMethod;
import com.vendora.payment.model.PaymentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

// Change it only while holding the lock on its bill (design ITER3 §4.1). Rows are never deleted.
// Columns marked updatable = false are also outside the UPDATE grant of vendora_app (V16 item 7, V17).
@Entity
@Table(name = "payments")
public class Payment extends TenantScopedEntity {

    @Column(name = "bill_id", nullable = false, updatable = false)
    private long billId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 15)
    private PaymentMethod method;

    @Column(name = "amount_satang", nullable = false, updatable = false)
    private long amountSatang;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private PaymentStatus status = PaymentStatus.PENDING;

    // Personal data: the id and the URL of a slip never leave the server.
    @Column(name = "slip_image_id")
    private Long slipImageId;

    @Column(name = "slip_uploaded_at")
    private Instant slipUploadedAt;

    // Cash only: what the customer handed over and the change given back (ck_payments_cash_fields).
    @Column(name = "cash_received_satang", updatable = false)
    private Long cashReceivedSatang;

    @Column(name = "change_satang", updatable = false)
    private Long changeSatang;

    @Column(name = "created_by_type", nullable = false, updatable = false, length = 10)
    private String createdByType;

    @Column(name = "created_by_user_id", updatable = false)
    private Long createdByUserId;

    @Column(name = "confirmed_by_user_id")
    private Long confirmedByUserId;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    // The shop-local day of confirmedAt. Kept so a void takes the sale back from the same day even if the shop
    // changes its timezone later (design ITER4 §3.1).
    @Column(name = "business_date")
    private LocalDate businessDate;

    @Column(name = "rejected_by_user_id")
    private Long rejectedByUserId;

    @Column(name = "rejected_at")
    private Instant rejectedAt;

    @Column(name = "reject_reason", length = 200)
    private String rejectReason;

    @Column(name = "voided_by_user_id")
    private Long voidedByUserId;

    @Column(name = "voided_at")
    private Instant voidedAt;

    @Column(name = "void_reason", length = 200)
    private String voidReason;

    @Column(name = "idempotency_key", updatable = false)
    private UUID idempotencyKey;

    protected Payment() {}

    // amountSatang is the bill total read under the lock, never a number from the client.
    public static Payment submitted(
            long billId, PaymentMethod method, long amountSatang, String createdByType, UUID idempotencyKey) {
        Payment p = new Payment();
        p.billId = billId;
        p.method = method;
        p.amountSatang = amountSatang;
        p.createdByType = createdByType;
        p.idempotencyKey = idempotencyKey;
        return p;
    }

    // A PENDING transfer the staff records for the customer (P8). Same rules as submitted().
    public static Payment submittedByStaff(
            long billId, PaymentMethod method, long amountSatang, long staffId, UUID idempotencyKey) {
        Payment p = submitted(billId, method, amountSatang, "STAFF", idempotencyKey);
        p.createdByUserId = staffId;
        return p;
    }

    // BR-PM3: cash is PAID the moment it is taken. cashReceivedSatang >= amountSatang is checked by the caller.
    public static Payment cash(
            long billId,
            long amountSatang,
            long cashReceivedSatang,
            long staffId,
            Instant now,
            LocalDate businessDate,
            UUID idempotencyKey) {
        Payment p = submitted(billId, PaymentMethod.CASH, amountSatang, "STAFF", idempotencyKey);
        p.createdByUserId = staffId;
        p.cashReceivedSatang = cashReceivedSatang;
        p.changeSatang = cashReceivedSatang - amountSatang;
        p.confirm(staffId, now, businessDate);
        return p;
    }

    // Design ITER6 §4.4: a bill with a total of 0, PAID at once with amount 0 and no idempotency key
    // (ck_payments_none).
    // createdByType: SYSTEM when an action closed it by itself, STAFF when the staff pressed "close". confirmedBy: the
    // staff behind the action, or null (allowed for SYSTEM only, ck_payments_paid_by).
    public static Payment none(
            long billId, String createdByType, Long createdByUserId, Long confirmedBy, Instant now, LocalDate day) {
        Payment p = submitted(billId, PaymentMethod.NONE, 0, createdByType, null);
        p.createdByUserId = createdByUserId;
        p.status = PaymentStatus.PAID;
        p.confirmedByUserId = confirmedBy;
        p.confirmedAt = now;
        p.businessDate = day;
        return p;
    }

    // PENDING -> PAID (BR-PM4). The caller checks the status first.
    public void confirm(long staffId, Instant now, LocalDate businessDate) {
        status = PaymentStatus.PAID;
        confirmedByUserId = staffId;
        confirmedAt = now;
        this.businessDate = businessDate;
    }

    // PAID -> VOIDED (BR-PM7). businessDate stays: it is the day the sale is taken back from.
    public void voidPaid(String reason, long staffId, Instant now) {
        status = PaymentStatus.VOIDED;
        voidReason = reason;
        voidedByUserId = staffId;
        voidedAt = now;
    }

    // Returns the slip that was there before, or null.
    public Long changeSlip(long imageId, Instant now) {
        Long old = slipImageId;
        slipImageId = imageId;
        slipUploadedAt = now;
        return old;
    }

    // staffId is null when a customer's cancel causes it.
    public void reject(String reason, Long staffId, Instant now) {
        status = PaymentStatus.REJECTED;
        rejectReason = reason;
        rejectedByUserId = staffId;
        rejectedAt = now;
    }

    public long getBillId() {
        return billId;
    }

    public PaymentMethod getMethod() {
        return method;
    }

    public long getAmountSatang() {
        return amountSatang;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public boolean hasSlip() {
        return slipImageId != null;
    }

    public String getRejectReason() {
        return rejectReason;
    }

    // Never put this in a response or a log (design ITER4 §2.6).
    public Long getSlipImageId() {
        return slipImageId;
    }

    public Long getCashReceivedSatang() {
        return cashReceivedSatang;
    }

    public Long getChangeSatang() {
        return changeSatang;
    }

    public String getCreatedByType() {
        return createdByType;
    }

    public Long getCreatedByUserId() {
        return createdByUserId;
    }

    public Long getConfirmedByUserId() {
        return confirmedByUserId;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public LocalDate getBusinessDate() {
        return businessDate;
    }

    public Long getRejectedByUserId() {
        return rejectedByUserId;
    }

    public Instant getRejectedAt() {
        return rejectedAt;
    }

    public Long getVoidedByUserId() {
        return voidedByUserId;
    }

    public Instant getVoidedAt() {
        return voidedAt;
    }

    public String getVoidReason() {
        return voidReason;
    }

    public UUID getIdempotencyKey() {
        return idempotencyKey;
    }
}
