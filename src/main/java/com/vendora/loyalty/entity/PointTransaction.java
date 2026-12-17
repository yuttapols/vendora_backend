package com.vendora.loyalty.entity;

import com.vendora.loyalty.model.PointType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.TenantId;

// A row of the points ledger (design ITER6 §1, §4, §5). Not a TenantScopedEntity: the table has no updated_at or
// version (V1). Written once and never changed: V20 revokes UPDATE and DELETE from vendora_app, so a correction is a
// new row. The balance in customers changes in the same transaction, through PointsQueries.
@Entity
@Immutable
@Table(name = "point_transactions")
public class PointTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @TenantId
    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private long customerId;

    @Column(name = "bill_id", updatable = false)
    private Long billId;

    @Column(name = "payment_id", updatable = false)
    private Long paymentId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private PointType type;

    @Column(nullable = false, updatable = false)
    private int points;

    @Column(name = "balance_after", nullable = false, updatable = false)
    private int balanceAfter;

    @Column(updatable = false, length = 200)
    private String note;

    // The queue number or the table name when the row was written; loyalty may not read bills (design §1).
    @Column(name = "ref_label", updatable = false, length = 40)
    private String refLabel;

    @Column(name = "created_by_user_id", updatable = false)
    private Long createdByUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PointTransaction() {}

    public static PointTransaction of(
            long customerId,
            Long billId,
            Long paymentId,
            PointType type,
            int points,
            int balanceAfter,
            String note,
            String refLabel,
            Long createdByUserId,
            Instant now) {
        PointTransaction t = new PointTransaction();
        t.customerId = customerId;
        t.billId = billId;
        t.paymentId = paymentId;
        t.type = type;
        t.points = points;
        t.balanceAfter = balanceAfter;
        t.note = note;
        t.refLabel = refLabel;
        t.createdByUserId = createdByUserId;
        t.createdAt = now;
        return t;
    }

    public Long getId() {
        return id;
    }

    public Long getCompanyId() {
        return companyId;
    }

    public long getCustomerId() {
        return customerId;
    }

    public Long getBillId() {
        return billId;
    }

    public Long getPaymentId() {
        return paymentId;
    }

    public PointType getType() {
        return type;
    }

    public int getPoints() {
        return points;
    }

    public int getBalanceAfter() {
        return balanceAfter;
    }

    public String getNote() {
        return note;
    }

    public String getRefLabel() {
        return refLabel;
    }

    public Long getCreatedByUserId() {
        return createdByUserId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
