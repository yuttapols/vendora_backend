package com.vendora.catalog.dto;

public record CategoryDto(long id, String name, String nameEn, int sortOrder, boolean active, long itemCount) {}
