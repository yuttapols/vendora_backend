package com.vendora.ordering.dto;

import jakarta.validation.constraints.NotNull;

public record OrderVersionRequest(
        @NotNull(message = "{validation.required}") Integer version) {}
