package com.vendora.inventory.dto;

// thumbnailUrl is the 400 px product image, or null.
public record StockItemDto(
        long productId,
        String name,
        String nameEn,
        long categoryId,
        String thumbnailUrl,
        boolean available,
        int stockQty,
        int lowStockThreshold,
        boolean lowStock,
        boolean soldOut) {

    public StockItemDto withThumbnail(String url) {
        return new StockItemDto(
                productId, name, nameEn, categoryId, url, available, stockQty, lowStockThreshold, lowStock, soldOut);
    }
}
