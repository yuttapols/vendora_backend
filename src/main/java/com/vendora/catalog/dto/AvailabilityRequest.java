package com.vendora.catalog.dto;

import jakarta.validation.constraints.NotNull;

public record AvailabilityRequest(
        @NotNull(message = "{validation.required}") Boolean available) {}
