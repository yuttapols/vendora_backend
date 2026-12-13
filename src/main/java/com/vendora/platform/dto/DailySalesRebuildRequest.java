package com.vendora.platform.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

// Design ITER4 §5.3 R7: days in the shop's timezone, both included, at most 366 days.
public record DailySalesRebuildRequest(
        @NotNull(message = "{validation.required}") LocalDate from,
        @NotNull(message = "{validation.required}") LocalDate to) {}
