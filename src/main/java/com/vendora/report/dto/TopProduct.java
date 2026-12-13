package com.vendora.report.dto;

// netSatang is the line total before bill discounts. name is the Thai name of the latest day sold in the range.
public record TopProduct(long productId, String name, long quantity, long netSatang) {}
