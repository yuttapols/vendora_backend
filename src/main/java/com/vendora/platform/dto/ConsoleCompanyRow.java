package com.vendora.platform.dto;

import java.time.Instant;

public record ConsoleCompanyRow(
        long id,
        String slug,
        String name,
        String shopType,
        String status,
        boolean published,
        String ownerEmail,
        Instant createdAt) {}
