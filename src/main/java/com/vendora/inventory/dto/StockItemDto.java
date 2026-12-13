package com.vendora.inventory.dto;

// thumbnailUrl stays null until product images are wired (task 2.4).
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
        boolean soldOut) {}
