package com.vendora.company.dto;

import jakarta.validation.constraints.NotNull;

public record OpenStateRequest(
        @NotNull(message = "{validation.notNull}") Boolean temporarilyClosed) {}
