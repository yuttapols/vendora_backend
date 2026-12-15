package com.vendora.receipt.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.vendora.receipt.model.ReceiptSnapshot;
import java.time.Instant;

// RC1 (design ITER5 §4.1): the latest receipt of a bill for the print page of the back office. paperWidth is the
// setting of today (the printer in use), not the one at issue time. The snapshot is whole, receivedBy included: it
// is printed on paper (doc 04 §7). Nulls are written, as in the contract.
@JsonInclude(JsonInclude.Include.ALWAYS)
public record AdminReceipt(
        long id,
        long billId,
        String receiptNo,
        Instant issuedAt,
        int printCount,
        boolean voided,
        Instant voidedAt,
        int paperWidth,
        ReceiptSnapshot snapshot) {}
