package com.vendora.catalog.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

// All or nothing. categoryId is required for MOVE only.
public record BulkRequest(
        @NotNull(message = "{validation.required}") @Size(min = 1, max = 100, message = "{validation.size}")
        List<@NotNull Long> ids,

        @NotNull(message = "{validation.required}")
        @Pattern(regexp = "ACTIVATE|DEACTIVATE|DELETE|MOVE", message = "{validation.oneOf}")
        String action,

        Long categoryId) {}
