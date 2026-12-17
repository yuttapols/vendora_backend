package com.vendora.report.dto;

// method: CASH, PROMPTPAY, BANK_TRANSFER or NONE (bills closed with a total of 0, amount always 0, design ITER6
// §4.4). Reports always list all four.
public record MethodTotal(String method, long amountSatang, long count) {}
