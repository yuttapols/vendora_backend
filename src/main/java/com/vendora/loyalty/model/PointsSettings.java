package com.vendora.loyalty.model;

// Design ITER6 §1: the points settings of a shop. earnSatangPerPoint: the satang paid for one point;
// redeemSatangPerPoint: what one point is worth in satang.
public record PointsSettings(boolean enabled, int earnSatangPerPoint, int redeemSatangPerPoint) {}
