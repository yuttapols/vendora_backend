package com.vendora.report.dto;

// method: CASH, PROMPTPAY or BANK_TRANSFER. Reports always list all three.
public record MethodTotal(String method, long amountSatang, long count) {}
