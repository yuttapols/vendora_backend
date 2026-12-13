package com.vendora.catalog.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

// Every live category of the shop, each once, in the new order. Capped so one request cannot make the service
// hash and lock thousands of ids (security-A L2); 200 is well above any real menu.
public record CategoryOrderRequest(
        @NotNull(message = "{validation.required}")
        @Size(max = CategoryOrderRequest.MAX_IDS, message = "{validation.size}")
        List<@NotNull Long> ids) {

    public static final int MAX_IDS = com.vendora.catalog.CatalogLimits.MAX_CATEGORIES;
}
