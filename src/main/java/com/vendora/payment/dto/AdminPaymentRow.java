package com.vendora.payment.dto;

import java.time.Instant;
import java.time.LocalDate;

// A payment for the back office (design ITER4 §3.4). guestPhone is masked for employees. Never add the slip, its
// URL or its image id: hasSlip only says that P3 has something to show.
public record AdminPaymentRow(
        long id,
        int version,
        long billId,
        String billType,
        String queueNo,
        String tableName,
        String guestName,
        String guestPhone,
        String method,
        long amountSatang,
        String status,
        boolean hasSlip,
        Long cashReceivedSatang,
        Long changeSatang,
        String createdByType,
        Instant createdAt,
        Instant confirmedAt,
        String confirmedByName,
        Instant rejectedAt,
        String rejectedByName,
        String rejectReason,
        Instant voidedAt,
        String voidedByName,
        String voidReason,
        LocalDate businessDate) {

    public AdminPaymentRow withGuestPhone(String phone) {
        return new AdminPaymentRow(
                id,
                version,
                billId,
                billType,
                queueNo,
                tableName,
                guestName,
                phone,
                method,
                amountSatang,
                status,
                hasSlip,
                cashReceivedSatang,
                changeSatang,
                createdByType,
                createdAt,
                confirmedAt,
                confirmedByName,
                rejectedAt,
                rejectedByName,
                rejectReason,
                voidedAt,
                voidedByName,
                voidReason,
                businessDate);
    }

    @Override
    public String toString() {
        return "AdminPaymentRow[id=" + id + "]";
    }
}
