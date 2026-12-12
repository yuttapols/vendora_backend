package com.vendora.common.response;

import java.util.List;

// page starts at 0 (doc 05 §8).
public record PageResponse<T>(List<T> items, int page, int size, long totalItems) {}
