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
//
// Added in Iteration 6 without raising v (design ITER6 §10.2): discounts and pointsEarned. A receipt issued before
// has neither (read as null): no discount lines, and one line "discount" when discountSatang > 0.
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
        String footer,
        List<Discount> discounts,
        Integer pointsEarned) {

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

    // Design ITER6 §10.1. kind: PROMOTION, MANUAL or POINTS; label/labelEn: the promotion name only; points: POINTS
    // only. No reason of a special discount and no promotion code.
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Discount(String kind, String label, String labelEn, Integer points, long amountSatang) {}

    // receivedBy: users.full_name of the staff who confirmed or took the payment, at issue time. null for a payment
    // NONE the system closed (the print page writes "system"). method NONE: a bill of 0 (design ITER6 §4.4).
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
