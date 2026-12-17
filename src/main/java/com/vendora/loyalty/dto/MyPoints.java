package com.vendora.loyalty.dto;

import com.vendora.common.response.CursorResponse;

// CP1 (design ITER6 §9.2).
public record MyPoints(
        int balance,
        boolean pointsEnabled,
        int earnSatangPerPoint,
        int redeemSatangPerPoint,
        CursorResponse<MyPointRow> items) {}
