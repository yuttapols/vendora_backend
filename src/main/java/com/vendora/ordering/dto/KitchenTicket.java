package com.vendora.ordering.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

// TK1 (design ITER5 §4.1, BR-R5). The queue number or the table, never the customer's name, phone or email, and no
// running number. Notes are kept: the kitchen needs them. When the shop hides prices (showPrice = false) the
// server sends no price at all: lineTotalSatang and subtotalSatang are null. orderUrl is the order page of the
// customer, printed as a QR code. Nulls are written, as in the contract.
@JsonInclude(JsonInclude.Include.ALWAYS)
public record KitchenTicket(
        long orderId,
        String channel,
        String queueNo,
        String tableName,
        Integer roundNo,
        String status,
        Instant placedAt,
        String timezone,
        String note,
        boolean showPrice,
        int paperWidth,
        List<Item> items,
        Long subtotalSatang,
        String orderUrl) {

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Item(
            String name, String nameEn, int quantity, String note, List<Option> options, Long lineTotalSatang) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Option(String name, String nameEn) {}
}
