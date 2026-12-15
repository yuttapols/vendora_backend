package com.vendora.company.service;

// What the receipt module may know about a shop when it issues a receipt (design ITER5 §1). logoUrl: the black and
// white PNG of the logo built from the stored image row, no HTTP call; null when the shop has no logo.
public record ReceiptShop(
        String name,
        String nameEn,
        String phone,
        String address,
        String taxId,
        String logoUrl,
        String footer,
        String slug) {}
