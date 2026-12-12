package com.vendora.company.dto;

public record CompanySummaryDto(long id, String slug, String name, String shopType, ThemeDto theme, String status) {}
