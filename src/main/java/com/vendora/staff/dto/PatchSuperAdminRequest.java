package com.vendora.staff.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record PatchSuperAdminRequest(
        @NotBlank(message = "{validation.required}")
        @Pattern(regexp = "ACTIVE|DISABLED", message = "{validation.oneOf}")
        String status) {}
