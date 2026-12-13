package com.vendora.catalog.entity;

import com.vendora.common.persistence.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;

// stock_qty is never written through the entity: only StockLevels changes it, with a movement (BR-S5).
@Entity
@Table(name = "products")
public class Product extends TenantScopedEntity {

    @Column(name = "category_id", nullable = false)
    private long categoryId;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "name_en", length = 100)
    private String nameEn;

    @Column(length = 500)
    private String description;

    @Column(name = "description_en", length = 500)
    private String descriptionEn;

    @Column(length = 40)
    private String sku;

    @Column(name = "price_satang", nullable = false)
    private long priceSatang;

    @Column(name = "full_price_satang")
    private Long fullPriceSatang;

    @Column(name = "image_id")
    private Long imageId;

    @Column(name = "is_available", nullable = false)
    private boolean available = true;

    @Column(name = "track_stock", nullable = false)
    private boolean trackStock;

    @Column(name = "stock_qty", nullable = false, insertable = false, updatable = false)
    private int stockQty;

    @Column(name = "low_stock_threshold", nullable = false)
    private int lowStockThreshold = 5;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected Product() {}

    public static Product create(ProductFields fields) {
        Product p = new Product();
        p.apply(fields);
        return p;
    }

    public void apply(ProductFields f) {
        categoryId = f.categoryId();
        name = f.name();
        nameEn = f.nameEn();
        description = f.description();
        descriptionEn = f.descriptionEn();
        sku = f.sku();
        priceSatang = f.priceSatang();
        fullPriceSatang = f.fullPriceSatang();
        available = f.available();
        trackStock = f.trackStock();
        lowStockThreshold = f.lowStockThreshold();
        sortOrder = f.sortOrder();
    }

    public void setAvailable(boolean available) {
        this.available = available;
    }

    // Returns the image id this product pointed at before, or null.
    public Long changeImage(Long newImageId) {
        Long old = imageId;
        imageId = newImageId;
        return old;
    }

    public void delete(Instant now) {
        deletedAt = now;
    }

    public long getCategoryId() {
        return categoryId;
    }

    public String getName() {
        return name;
    }

    public String getNameEn() {
        return nameEn;
    }

    public String getDescription() {
        return description;
    }

    public String getDescriptionEn() {
        return descriptionEn;
    }

    public String getSku() {
        return sku;
    }

    public long getPriceSatang() {
        return priceSatang;
    }

    public Long getFullPriceSatang() {
        return fullPriceSatang;
    }

    public Long getImageId() {
        return imageId;
    }

    public boolean isAvailable() {
        return available;
    }

    public boolean isTrackStock() {
        return trackStock;
    }

    public int getStockQty() {
        return stockQty;
    }

    public int getLowStockThreshold() {
        return lowStockThreshold;
    }

    public int getSortOrder() {
        return sortOrder;
    }
}
