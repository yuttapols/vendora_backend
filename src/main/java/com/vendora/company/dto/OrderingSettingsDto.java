package com.vendora.company.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

// In a PUT, queuePrefix and tableOrderRequiresOpenBill may be missing: the shop keeps its value.
public record OrderingSettingsDto(
        @NotNull(message = "{validation.required}") Boolean employeeCanAdjustStock,

        @Pattern(regexp = "[A-Z]{1,3}", message = "{validation.pattern.queuePrefix}")
        String queuePrefix,

        Boolean tableOrderRequiresOpenBill) {}
