package com.vendora.company.dto;

import java.util.List;

// Seen by anyone: never add account numbers, PromptPay ids or internal ids.
// closedReason: SUSPENDED, TEMPORARILY_CLOSED, OUTSIDE_HOURS or null.
public record PublicShopDto(
        String slug,
        String name,
        String nameEn,
        String logoUrl,
        String shopType,
        ThemeDto theme,
        String defaultLocale,
        List<BusinessHourDto> hours,
        String timezone,
        boolean isOpenNow,
        String closedReason,
        List<String> paymentMethods,
        List<String> capabilities,
        // Design ITER6 §8: null when the shop has points off.
        Points points) {

    public record Points(int earnSatangPerPoint, int redeemSatangPerPoint) {}
}
