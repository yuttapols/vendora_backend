package com.vendora.catalog.dto;

// version is the product's new version: changing the image counts as an edit.
public record ProductImageDto(String imageUrl, String thumbnailUrl, int version) {}
