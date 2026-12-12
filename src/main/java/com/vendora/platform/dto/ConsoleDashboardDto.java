package com.vendora.platform.dto;

import java.util.Map;

// todaySalesSatang is 0 until daily sales exist (Iteration 5).
public record ConsoleDashboardDto(
        Map<String, Long> byStatus,
        Map<String, Long> byShopType,
        long newLast7Days,
        long todaySalesSatang,
        long outboxDead) {}
