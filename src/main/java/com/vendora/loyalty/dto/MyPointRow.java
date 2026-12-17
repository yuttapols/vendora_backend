package com.vendora.loyalty.dto;

import java.time.Instant;

// CP1 (design ITER6 §9.2): what the member sees of a row. No staff name and no bill id; the note only on ADJUST
// (the other notes are for the shop).
public record MyPointRow(String type, int points, int balanceAfter, String refLabel, String note, Instant createdAt) {}
