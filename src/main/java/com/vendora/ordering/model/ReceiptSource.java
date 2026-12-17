package com.vendora.ordering.model;

import java.util.List;

// What the receipt module may know about a paid bill (design ITER5 §1). No customer data except guestEmail and
// locale, which only choose where and in which language the receipt mail goes; they never enter the snapshot.
// billType: QUEUE or TABLE. lines: items of the orders that are not cancelled, oldest order first, then item id.
// The discount parts are read from the locked bill row (design ITER6 §10.2); promoName/promoNameEn come with phase 2
// and are null until then.
public record ReceiptSource(
        String billType,
        String publicToken,
        String queueNo,
        String tableName,
        long subtotalSatang,
        long discountSatang,
        int pointsRedeemed,
        long totalSatang,
        long promoDiscountSatang,
        String promoName,
        String promoNameEn,
        long manualDiscountSatang,
        long pointsDiscountSatang,
        List<Line> lines,
        String guestEmail,
        String locale) {

    public record Line(
            String name,
            String nameEn,
            int quantity,
            long unitPriceSatang,
            long optionsTotalSatang,
            long lineTotalSatang,
            List<Option> options) {}

    public record Option(String group, String name, String nameEn, long priceDeltaSatang) {}

    public List<DiscountLine> discounts() {
        return DiscountLine.of(
                promoDiscountSatang,
                promoName,
                promoNameEn,
                manualDiscountSatang,
                pointsRedeemed,
                pointsDiscountSatang);
    }

    @Override
    public String toString() {
        return "ReceiptSource[billType=" + billType + ", lines=" + lines.size() + ", guestEmail=***]";
    }
}
