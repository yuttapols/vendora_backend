package com.vendora.ordering.dto;

// The tokens open the order and the bill: never log this.
public record QueueOrderResponse(
        String orderPublicToken, String billPublicToken, String queueNo, long totalSatang, String paymentMethod) {

    @Override
    public String toString() {
        return "QueueOrderResponse[queueNo=" + queueNo + "]";
    }
}
