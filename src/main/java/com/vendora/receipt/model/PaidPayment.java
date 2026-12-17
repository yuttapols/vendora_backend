package com.vendora.receipt.model;

import java.time.Instant;
import java.time.LocalDate;

// A payment that has just become PAID, built by the payment module so receipt never sees Payment (design ITER5 §1).
// method: CASH, PROMPTPAY, BANK_TRANSFER or NONE (a bill of 0, design ITER6 §4.4). cashReceivedSatang and
// changeSatang are null unless the method is CASH. paidAt is the confirmed_at of the payment; businessDate its
// business_date (the shop's day, gives the year). confirmedByUserId: null for a payment NONE the system closed.
// pointsEarned: what the member got for this payment, 0 when none (design ITER6 §4.1 step 3, before issue).
public record PaidPayment(
        long paymentId,
        long billId,
        String method,
        long amountSatang,
        Long cashReceivedSatang,
        Long changeSatang,
        Instant paidAt,
        LocalDate businessDate,
        Long confirmedByUserId,
        int pointsEarned) {}
