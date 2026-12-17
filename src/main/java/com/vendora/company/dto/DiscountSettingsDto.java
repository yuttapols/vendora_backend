package com.vendora.company.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

// DS1, DS2 (design ITER6 §7, §8): the most an EMPLOYEE may take off one bill. 0 = that cap is not used; 0 for both =
// an employee may give no special discount at all.
public record DiscountSettingsDto(
        @NotNull(message = "{validation.required}")
        @Min(value = 0, message = "{validation.min}")
        @Max(value = 100_000_000L, message = "{validation.max}")
        Long employeeMaxSatang,

        @NotNull(message = "{validation.required}")
        @Min(value = 0, message = "{validation.min}")
        @Max(value = 100, message = "{validation.max}")
        Integer employeeMaxPercent) {}
