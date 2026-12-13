package com.vendora.ordering.dto;

// The tokens open the order and the bill: never log this.
public record TableOrderResponse(
        String orderPublicToken, String billPublicToken, int roundNo, long subtotalSatang, long billTotalSatang) {

    @Override
    public String toString() {
        return "TableOrderResponse[roundNo=" + roundNo + "]";
    }
}
