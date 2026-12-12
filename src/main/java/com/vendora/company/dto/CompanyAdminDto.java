package com.vendora.company.dto;

import java.time.Instant;

// Full shop data for the Vendora console.
public record CompanyAdminDto(
        long id,
        String slug,
        String name,
        String nameEn,
        String shopType,
        String status,
        String suspendedReason,
        boolean published,
        String phone,
        String address,
        String taxId,
        String defaultLocale,
        Instant createdAt,
        Instant onboardingCompletedAt) {}
