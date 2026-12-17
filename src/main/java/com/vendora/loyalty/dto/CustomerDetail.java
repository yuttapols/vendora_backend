package com.vendora.loyalty.dto;

import com.vendora.common.response.CursorResponse;
import java.time.Instant;

// CU2, CU4 (design ITER6 §9.1): the row of CU1, the member's language and the first page of CU3. Shop admin only.
public record CustomerDetail(
        long id,
        String displayName,
        String phone,
        String email,
        int pointsBalance,
        String status,
        Instant createdAt,
        Instant lastLoginAt,
        String locale,
        CursorResponse<PointRow> history) {

    @Override
    public String toString() {
        return "CustomerDetail[id=" + id + "]";
    }
}
