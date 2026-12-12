package com.vendora.inventory.dto;

public record StockAdjustResult(long productId, int stockQty, boolean lowStock, boolean soldOut, long movementId) {}
