package com.vendora.catalog.dto;

import java.time.Instant;
import java.util.List;

// lowStock (BR-S7) and soldOut (BR-S8) are computed here so clients do not repeat the rule.
// description and optionGroups are left out (null) in list responses.
public record ProductDto(
        long id,
        long categoryId,
        String name,
        String nameEn,
        String description,
        String descriptionEn,
        String sku,
        long priceSatang,
        Long fullPriceSatang,
        String imageUrl,
        String thumbnailUrl,
        boolean available,
        boolean trackStock,
        int stockQty,
        int lowStockThreshold,
        boolean lowStock,
        boolean soldOut,
        int sortOrder,
        int version,
        Instant updatedAt,
        List<OptionGroupDto> optionGroups) {

    public ProductDto withImage(String imageUrl, String thumbnailUrl) {
        return new ProductDto(
                id,
                categoryId,
                name,
                nameEn,
                description,
                descriptionEn,
                sku,
                priceSatang,
                fullPriceSatang,
                imageUrl,
                thumbnailUrl,
                available,
                trackStock,
                stockQty,
                lowStockThreshold,
                lowStock,
                soldOut,
                sortOrder,
                version,
                updatedAt,
                optionGroups);
    }

    public static boolean lowStock(boolean trackStock, int stockQty, int threshold) {
        return trackStock && stockQty <= threshold;
    }

    public static boolean soldOut(boolean trackStock, int stockQty) {
        return trackStock && stockQty == 0;
    }
}
