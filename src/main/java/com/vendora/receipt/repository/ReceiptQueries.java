package com.vendora.receipt.repository;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

// The only columns of receipts that may change (V18 grants UPDATE on print_count and voided_at only). Plain SQL with
// company_id in the WHERE, outside dirty checking.
@Repository
public class ReceiptQueries {

    // RC2: the count after this print and the number of the receipt.
    public record Printed(int printCount, String receiptNo) {}

    private final JdbcClient jdbc;

    public ReceiptQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // BR-PM7. Set once: a receipt already voided keeps its first voided_at. UNIQUE (payment_id) means at most one
    // row. Empty when the payment has no receipt (paid before Iteration 5) or it was already voided.
    public Optional<String> voidOfPayment(long companyId, long paymentId, Instant now) {
        return jdbc.sql("""
                        UPDATE receipts SET voided_at = :now
                         WHERE company_id = :cid AND payment_id = :paymentId AND voided_at IS NULL
                        RETURNING receipt_no
                        """)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .param("cid", companyId)
                .param("paymentId", paymentId)
                .query(String.class)
                .optional();
    }

    // RC2 (design ITER5 §4.2). Atomic, no lock on the bill: two prints at once get two different counts. Empty when
    // the receipt does not exist or belongs to another shop. A voided receipt is counted like any other.
    public Optional<Printed> printed(long companyId, long receiptId) {
        return jdbc.sql("""
                        UPDATE receipts SET print_count = print_count + 1
                         WHERE company_id = :cid AND id = :id
                        RETURNING print_count, receipt_no
                        """)
                .param("cid", companyId)
                .param("id", receiptId)
                .query((rs, row) -> new Printed(rs.getInt("print_count"), rs.getString("receipt_no")))
                .optional();
    }
}
