package com.vendora.ordering.model;

import java.util.List;

// Result of pricing: names and prices here are the snapshot stored with the order.
public record PricedOrder(List<Line> lines, long subtotalSatang) {

    public record Line(
            long productId,
            String name,
            String nameEn,
            long unitPriceSatang,
            Long fullUnitPriceSatang,
            long optionsTotalSatang,
            int quantity,
            long lineTotalSatang,
            String note,
            List<Choice> options) {}

    public record Choice(long optionId, String groupName, String name, String nameEn, long priceDeltaSatang) {}
}
