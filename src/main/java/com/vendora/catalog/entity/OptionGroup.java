package com.vendora.catalog.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.TenantId;

// Uses the version of its product for optimistic locking (design §3 item 8). Soft deleted only (C4).
@Entity
@Table(name = "option_groups")
public class OptionGroup {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @TenantId
    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private long productId;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(name = "name_en", length = 60)
    private String nameEn;

    @Column(name = "min_select", nullable = false)
    private short minSelect;

    @Column(name = "max_select", nullable = false)
    private short maxSelect;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected OptionGroup() {}

    public OptionGroup(long productId) {
        this.productId = productId;
    }

    public void update(String name, String nameEn, int minSelect, int maxSelect, int sortOrder) {
        this.name = name;
        this.nameEn = nameEn;
        this.minSelect = (short) minSelect;
        this.maxSelect = (short) maxSelect;
        this.sortOrder = sortOrder;
    }

    public void delete(Instant now) {
        deletedAt = now;
    }

    public Long getId() {
        return id;
    }

    public long getProductId() {
        return productId;
    }

    public String getName() {
        return name;
    }

    public String getNameEn() {
        return nameEn;
    }

    public int getMinSelect() {
        return minSelect;
    }

    public int getMaxSelect() {
        return maxSelect;
    }
}
