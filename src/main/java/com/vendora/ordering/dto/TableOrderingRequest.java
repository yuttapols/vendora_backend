package com.vendora.ordering.dto;

import jakarta.validation.constraints.NotNull;

public record TableOrderingRequest(
        @NotNull(message = "{validation.notNull}") Boolean enabled) {}
