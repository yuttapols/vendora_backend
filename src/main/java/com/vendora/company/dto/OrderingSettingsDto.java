package com.vendora.company.dto;

import jakarta.validation.constraints.NotNull;

// Only the stock permission in Iteration 2; the rest of /settings/ordering comes later as optional fields (Q9).
public record OrderingSettingsDto(
        @NotNull(message = "{validation.required}") Boolean employeeCanAdjustStock) {}
