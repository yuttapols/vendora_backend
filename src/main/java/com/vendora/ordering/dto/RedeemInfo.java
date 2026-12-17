package com.vendora.ordering.dto;

// CP2 (design ITER6 §10.3): what the member asking may redeem on a bill. billMember is YOU, OTHER or NONE and never
// says who the other member is. maxRedeemable = min(balance, floor(what is left after the promotion and the special
// discount / rate)), 0 when canRedeem is false.
public record RedeemInfo(
        boolean pointsEnabled,
        int balance,
        int redeemSatangPerPoint,
        int maxRedeemable,
        int pointsRedeemed,
        String billMember,
        boolean canRedeem) {}
