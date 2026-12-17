package com.vendora.company.service;

// The points settings of a shop as stored (design ITER6 §8). The loyalty module turns it into its own PointsSettings;
// company may not know loyalty.
public record PointsRates(boolean enabled, int earnSatangPerPoint, int redeemSatangPerPoint) {}
