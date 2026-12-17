package com.vendora.loyalty.dto;

import com.vendora.common.security.Masking;
import java.time.Instant;

// CU1 (design ITER6 §9.1). phone and email are masked for an EMPLOYEE (design §6.1); never log them.
public record CustomerRow(
        long id,
        String displayName,
        String phone,
        String email,
        int pointsBalance,
        String status,
        Instant createdAt,
        Instant lastLoginAt) {

    public CustomerRow masked() {
        return new CustomerRow(
                id,
                displayName,
                phone == null ? null : Masking.phone(phone),
                email == null ? null : Masking.email(email),
                pointsBalance,
                status,
                createdAt,
                lastLoginAt);
    }

    @Override
    public String toString() {
        return "CustomerRow[id=" + id + "]";
    }
}
