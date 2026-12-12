package com.vendora.catalog.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.TenantId;

// Soft deleted only: order_item_options keeps pointing at it (design C4).
@Entity
@Table(name = "options")
public class ProductOption {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @TenantId
    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "option_group_id", nullable = false, updatable = false)
    private long optionGroupId;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(name = "name_en", length = 60)
    private String nameEn;

    @Column(name = "price_delta_satang", nullable = false)
    private long priceDeltaSatang;

    @Column(name = "is_available", nullable = false)
    private boolean available = true;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected ProductOption() {}

    public ProductOption(long optionGroupId) {
        this.optionGroupId = optionGroupId;
    }

    public void update(String name, String nameEn, long priceDeltaSatang, boolean available, int sortOrder) {
        this.name = name;
        this.nameEn = nameEn;
        this.priceDeltaSatang = priceDeltaSatang;
        this.available = available;
        this.sortOrder = sortOrder;
    }

    public void delete(Instant now) {
        deletedAt = now;
    }

    public Long getId() {
        return id;
    }

    public long getOptionGroupId() {
        return optionGroupId;
    }

    public String getName() {
        return name;
    }

    public String getNameEn() {
        return nameEn;
    }

    public long getPriceDeltaSatang() {
        return priceDeltaSatang;
    }

    public boolean isAvailable() {
        return available;
    }
}
