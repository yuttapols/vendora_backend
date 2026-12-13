package com.vendora.company.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

// In a PUT, queuePrefix, tableOrderRequiresOpenBill and employeeCanViewReports may be missing: the shop keeps its
// value. A GET always fills all of them.
public record OrderingSettingsDto(
        @NotNull(message = "{validation.required}") Boolean employeeCanAdjustStock,

        @Pattern(regexp = "[A-Z]{1,3}", message = "{validation.pattern.queuePrefix}")
        String queuePrefix,

        Boolean tableOrderRequiresOpenBill,

        // Design ITER4 §5.3: employees may see the sales report and the money on the dashboard.
        Boolean employeeCanViewReports) {}
