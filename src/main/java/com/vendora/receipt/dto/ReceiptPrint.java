package com.vendora.receipt.dto;

// RC2. isCopy from the second print on (BR-R4).
public record ReceiptPrint(int printCount, boolean isCopy) {}
