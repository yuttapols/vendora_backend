package com.vendora.receipt.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TenantId;
import org.hibernate.type.SqlTypes;

// Design ITER5 §3.4. Not a TenantScopedEntity: receipts has no created_at, updated_at or version column (V1), and
// ddl-auto=validate would reject them. Scoped the same way with @TenantId.
//
// Append-only (V18): vendora_app may UPDATE only print_count and voided_at, and never DELETE. Every other column is
// updatable = false; print_count and voided_at have no setter and change only through ReceiptQueries (plain SQL),
// never through dirty checking.
@Entity
@Table(name = "receipts")
public class Receipt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @TenantId
    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "bill_id", nullable = false, updatable = false)
    private long billId;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private long paymentId;

    @Column(name = "receipt_no", nullable = false, updatable = false, length = 20)
    private String receiptNo;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private Instant issuedAt;

    // JSON written by the application's JsonMapper from ReceiptSnapshot; Hibernate passes the String through.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false)
    private String snapshot;

    @Column(name = "print_count", nullable = false)
    private int printCount;

    @Column(name = "voided_at")
    private Instant voidedAt;

    protected Receipt() {}

    // issuedAt is the paidAt of the payment.
    public static Receipt issue(long billId, long paymentId, String receiptNo, Instant issuedAt, String snapshot) {
        Receipt r = new Receipt();
        r.billId = billId;
        r.paymentId = paymentId;
        r.receiptNo = receiptNo;
        r.issuedAt = issuedAt;
        r.snapshot = snapshot;
        return r;
    }

    public Long getId() {
        return id;
    }

    public Long getCompanyId() {
        return companyId;
    }

    public long getBillId() {
        return billId;
    }

    public long getPaymentId() {
        return paymentId;
    }

    public String getReceiptNo() {
        return receiptNo;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public String getSnapshot() {
        return snapshot;
    }

    public int getPrintCount() {
        return printCount;
    }

    public Instant getVoidedAt() {
        return voidedAt;
    }
}
