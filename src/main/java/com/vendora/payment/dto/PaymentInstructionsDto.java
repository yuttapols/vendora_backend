package com.vendora.payment.dto;

// PROMPTPAY fills payload; BANK_TRANSFER fills the bank fields. Empty fields are left out of the JSON.
public record PaymentInstructionsDto(
        String method,
        long amountSatang,
        String payload,
        String bankCode,
        String bankName,
        String accountName,
        String accountNo) {

    @Override
    public String toString() {
        return "PaymentInstructionsDto[***]";
    }
}
