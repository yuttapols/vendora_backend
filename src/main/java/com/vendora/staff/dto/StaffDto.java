package com.vendora.staff.dto;

import java.time.Instant;

public record StaffDto(long id, String email, String fullName, String role, String status, Instant lastLoginAt) {}
