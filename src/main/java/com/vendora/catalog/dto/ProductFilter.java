package com.vendora.catalog.dto;

// Filters of GET /products. q is trimmed text, matched literally.
public record ProductFilter(Long categoryId, String q, Boolean available, boolean lowStock) {}
