package com.vendora.catalog.entity;

// Editable product fields, already validated and normalized.
public record ProductFields(
        long categoryId,
        String name,
        String nameEn,
        String description,
        String descriptionEn,
        String sku,
        long priceSatang,
        Long fullPriceSatang,
        boolean available,
        boolean trackStock,
        int lowStockThreshold,
        int sortOrder) {}
