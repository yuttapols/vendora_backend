package com.vendora.company.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

// PT1, PT2 (design ITER6 §8). Both rates are required even with points off. earnSatangPerPoint: 1-1,000 baht for
// one point; redeemSatangPerPoint: what one point is worth, 0.01-100 baht.
public record PointsSettingsDto(
        @NotNull(message = "{validation.required}") Boolean enabled,

        @NotNull(message = "{validation.required}")
        @Min(value = 100, message = "{validation.min}")
        @Max(value = 100_000, message = "{validation.max}")
        Integer earnSatangPerPoint,

        @NotNull(message = "{validation.required}")
        @Min(value = 1, message = "{validation.min}")
        @Max(value = 10_000, message = "{validation.max}")
        Integer redeemSatangPerPoint) {}
