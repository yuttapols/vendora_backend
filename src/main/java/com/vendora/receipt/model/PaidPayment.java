package com.vendora.receipt.model;

import java.time.Instant;
import java.time.LocalDate;

// A payment that has just become PAID, built by the payment module so receipt never sees Payment (design ITER5 §1).
// method: CASH, PROMPTPAY or BANK_TRANSFER. cashReceivedSatang and changeSatang are null unless the method is CASH.
// paidAt is the confirmed_at of the payment; businessDate its business_date (the shop's day, gives the year).
public record PaidPayment(
        long paymentId,
        long billId,
        String method,
        long amountSatang,
        Long cashReceivedSatang,
        Long changeSatang,
        Instant paidAt,
        LocalDate businessDate,
        long confirmedByUserId) {}
