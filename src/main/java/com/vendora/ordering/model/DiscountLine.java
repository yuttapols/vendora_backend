package com.vendora.ordering.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.ArrayList;
import java.util.List;

// Design ITER6 §10.1: one line of the bill discount, the same shape in BillView, AdminBill, the receipt snapshot and
// PublicReceipt. kind: PROMOTION, MANUAL or POINTS. label/labelEn: the promotion name, null for the other kinds
// (the client writes "Special discount" or "N points"). points: POINTS only. Never the reason of a special
// discount or a promotion code.
@JsonInclude(JsonInclude.Include.ALWAYS)
public record DiscountLine(String kind, String label, String labelEn, Integer points, long amountSatang) {

    public static final String PROMOTION = "PROMOTION";
    public static final String MANUAL = "MANUAL";
    public static final String POINTS = "POINTS";

    // In the order of the formula (design §3.2), without the parts that are 0.
    public static List<DiscountLine> of(
            long promoSatang,
            String promoName,
            String promoNameEn,
            long manualSatang,
            int pointsRedeemed,
            long pointsSatang) {
        List<DiscountLine> lines = new ArrayList<>(3);
        if (promoSatang > 0) {
            lines.add(new DiscountLine(PROMOTION, promoName, promoNameEn, null, promoSatang));
        }
        if (manualSatang > 0) {
            lines.add(new DiscountLine(MANUAL, null, null, null, manualSatang));
        }
        if (pointsSatang > 0) {
            lines.add(new DiscountLine(POINTS, null, null, pointsRedeemed, pointsSatang));
        }
        return List.copyOf(lines);
    }
}
