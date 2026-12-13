package com.vendora.inventory.dto;

import java.time.Instant;

// from is inclusive, to is exclusive; both already converted from shop-local dates.
public record MovementFilter(Long productId, String reason, Instant from, Instant to) {}
