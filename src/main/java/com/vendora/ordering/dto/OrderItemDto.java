package com.vendora.ordering.dto;

import java.util.List;

// Names and prices as they were when the order was placed, in the language of the request.
public record OrderItemDto(
        String name,
        int quantity,
        long unitPriceSatang,
        Long fullUnitPriceSatang,
        long optionsTotalSatang,
        long lineTotalSatang,
        String note,
        List<Option> options) {

    public record Option(String groupName, String name, long priceDeltaSatang) {}
}
