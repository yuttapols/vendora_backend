package com.vendora.ordering.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.TenantId;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// No version column: changes that race with an order lock the row instead.
@Entity
@Table(name = "dining_tables")
@EntityListeners(AuditingEntityListener.class)
public class DiningTable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @TenantId
    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(nullable = false, length = 30)
    private String name;

    private Short seats;

    // A key to the table: never in a log, an audit row or the table list.
    @Column(name = "qr_token", nullable = false, length = 43)
    private String qrToken;

    @Column(name = "ordering_enabled", nullable = false)
    private boolean orderingEnabled = true;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected DiningTable() {}

    public static DiningTable create(String name, Integer seats, int sortOrder, String qrToken) {
        DiningTable t = new DiningTable();
        t.update(name, seats, sortOrder);
        t.qrToken = qrToken;
        return t;
    }

    public void update(String name, Integer seats, int sortOrder) {
        this.name = name;
        this.seats = seats == null ? null : seats.shortValue();
        this.sortOrder = sortOrder;
    }

    public void replaceQrToken(String qrToken) {
        this.qrToken = qrToken;
    }

    public void setOrderingEnabled(boolean orderingEnabled) {
        this.orderingEnabled = orderingEnabled;
    }

    public void delete(Instant now) {
        deletedAt = now;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public Integer getSeats() {
        return seats == null ? null : seats.intValue();
    }

    public String getQrToken() {
        return qrToken;
    }

    public boolean isOrderingEnabled() {
        return orderingEnabled;
    }

    public int getSortOrder() {
        return sortOrder;
    }
}
