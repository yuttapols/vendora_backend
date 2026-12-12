package com.vendora.company.dto;

// reason: INVALID_FORMAT, RESERVED, TAKEN or null.
public record SlugAvailabilityResponse(boolean available, String reason, String normalized) {}
