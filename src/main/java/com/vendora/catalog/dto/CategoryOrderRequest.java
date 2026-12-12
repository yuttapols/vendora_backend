package com.vendora.catalog.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

// Every live category of the shop, each once, in the new order.
public record CategoryOrderRequest(
        @NotNull(message = "{validation.required}") List<@NotNull Long> ids) {}
