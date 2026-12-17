package com.vendora.ordering.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

// CP3 (design ITER6 §5.1 step 5). The worth of the points is worked out by the server, never sent.
public record RedeemPointsRequest(
        @NotNull(message = "{validation.required}")
        @Min(value = 1, message = "{validation.points.range}")
        @Max(value = 1_000_000, message = "{validation.points.range}")
        Integer points) {}
