package com.vendora.staff.dto;

import jakarta.validation.constraints.Pattern;

// Null fields stay unchanged.
public record PatchStaffRequest(
        @Pattern(regexp = "ADMIN_COMPANY|EMPLOYEE", message = "{validation.oneOf}")
        String role,

        @Pattern(regexp = "ACTIVE|DISABLED", message = "{validation.oneOf}")
        String status) {}
