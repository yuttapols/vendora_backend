package com.vendora.receipt.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.vendora.receipt.model.ReceiptSnapshot;
import java.time.Instant;
import java.util.List;

// RC3 (design ITER5 §4.1): what a holder of the bill link sees. The snapshot without the name of the staff who took
// the money (design §2 rule 5), plus whether the receipt was voided. No ids, no customer data (the snapshot has
// none). Nulls are written, as in the contract. discounts and pointsEarned (design ITER6 §10.2): [] and 0 for a
// receipt issued before Iteration 6.
@JsonInclude(JsonInclude.Include.ALWAYS)
public record PublicReceipt(
        String receiptNo,
        Instant issuedAt,
        String timezone,
        boolean voided,
        ReceiptSnapshot.Shop shop,
        ReceiptSnapshot.Bill bill,
        List<ReceiptSnapshot.Line> lines,
        long subtotalSatang,
        long discountSatang,
        int pointsRedeemed,
        long totalSatang,
        Payment payment,
        String footer,
        List<ReceiptSnapshot.Discount> discounts,
        int pointsEarned) {

    // ReceiptSnapshot.Payment without receivedBy.
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Payment(
            String method, long amountSatang, Long cashReceivedSatang, Long changeSatang, Instant paidAt) {}

    public static PublicReceipt of(ReceiptSnapshot s, boolean voided) {
        ReceiptSnapshot.Payment p = s.payment();
        return new PublicReceipt(
                s.receiptNo(),
                s.issuedAt(),
                s.timezone(),
                voided,
                s.shop(),
                s.bill(),
                s.lines(),
                s.subtotalSatang(),
                s.discountSatang(),
                s.pointsRedeemed(),
                s.totalSatang(),
                p == null
                        ? null
                        : new Payment(
                                p.method(), p.amountSatang(), p.cashReceivedSatang(), p.changeSatang(), p.paidAt()),
                s.footer(),
                s.discounts() == null ? List.of() : s.discounts(),
                s.pointsEarned() == null ? 0 : s.pointsEarned());
    }
}
