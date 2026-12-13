package com.vendora.catalog.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

// Replaces the whole set. A group or option of this product that is not listed is soft deleted.
public record OptionGroupsRequest(
        @NotNull(message = "{validation.required}") Integer version,

        @NotNull(message = "{validation.required}") @Size(max = 20, message = "{validation.size}")
        List<@NotNull @Valid OptionGroupRequest> groups) {}
