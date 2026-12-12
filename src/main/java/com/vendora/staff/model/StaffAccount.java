package com.vendora.staff.model;

import java.time.Instant;

// Read model other modules get instead of the User entity.
public record StaffAccount(
        long id,
        Long companyId,
        String email,
        String passwordHash,
        String fullName,
        UserRole role,
        UserStatus status,
        String locale,
        Instant emailVerifiedAt,
        int tokenVersion,
        Instant lastLoginAt) {

    @Override
    public String toString() {
        return "StaffAccount[id=" + id + ", role=" + role + ", status=" + status + "]";
    }
}
