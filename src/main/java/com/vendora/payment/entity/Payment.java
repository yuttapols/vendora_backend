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
import java.util.UUID;

// Change it only while holding the lock on its bill (design ITER3 §4.1). Rows are never deleted.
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

    @Column(name = "created_by_type", nullable = false, updatable = false, length = 10)
    private String createdByType;

    @Column(name = "rejected_by_user_id")
    private Long rejectedByUserId;

    @Column(name = "rejected_at")
    private Instant rejectedAt;

    @Column(name = "reject_reason", length = 200)
    private String rejectReason;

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
}
