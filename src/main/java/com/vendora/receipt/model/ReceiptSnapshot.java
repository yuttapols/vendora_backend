package com.vendora.receipt.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

// receipts.snapshot (design ITER5 §3.3, BR-R3), written once when the receipt is issued and never changed. The one
// shape that both the backend and the frontend read.
//
// No ids, no customer data (name, phone, email, notes) and no full price before a discount: the row can never be
// edited, so it could not be anonymized (doc 08 §11). receivedBy is printed on paper only, never sent to the customer.
//
// Versions: an optional field may be added without raising v, and readers ignore fields they do not know. Changing
// the meaning or type of a field, or removing one, raises v, and readers must still read every v ever issued.
// Nulls are written so every version 1 snapshot has the same keys.
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonIgnoreProperties(ignoreUnknown = true)
public record ReceiptSnapshot(
        int v,
        String receiptNo,
        Instant issuedAt,
        LocalDate businessDate,
        String timezone,
        Shop shop,
        Bill bill,
        List<Line> lines,
        long subtotalSatang,
        long discountSatang,
        int pointsRedeemed,
        long totalSatang,
        Payment payment,
        String footer) {

    public static final int VERSION = 1;

    // logoUrl: the URL at issue time; the print page hides the image when it no longer loads.
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Shop(String name, String nameEn, String phone, String address, String taxId, String logoUrl) {}

    // type: QUEUE or TABLE.
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Bill(String type, String queueNo, String tableName) {}

    // One line per order item, the same lines as the bill.
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Line(
            String name,
            String nameEn,
            int quantity,
            long unitPriceSatang,
            long optionsTotalSatang,
            long lineTotalSatang,
            List<Option> options) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Option(String group, String name, String nameEn, long priceDeltaSatang) {}

    // receivedBy: users.full_name of the staff who confirmed or took the payment, at issue time.
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Payment(
            String method,
            long amountSatang,
            Long cashReceivedSatang,
            Long changeSatang,
            Instant paidAt,
            String receivedBy) {}
}
