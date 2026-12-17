package com.vendora.receipt.service;

import com.vendora.common.numbering.CounterService;
import com.vendora.common.tenant.ShopDirectory;
import com.vendora.company.service.CompanySettingsService;
import com.vendora.company.service.ReceiptShop;
import com.vendora.ordering.model.ReceiptSource;
import com.vendora.ordering.service.BillAccess;
import com.vendora.receipt.entity.Receipt;
import com.vendora.receipt.model.PaidPayment;
import com.vendora.receipt.model.ReceiptSnapshot;
import com.vendora.receipt.repository.ReceiptQueries;
import com.vendora.receipt.repository.ReceiptRepository;
import com.vendora.staff.service.UserAccountService;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

// Issues and voids receipts inside the transaction of the payment (design ITER5 §3, BR-PM5, BR-PM7, BR-R1-3). Never
// REQUIRES_NEW and never swallows an error: if any step fails, the payment, the bill, the sales, the receipt and its
// mail roll back together, and so does the receipt number. No HTTP call in here.
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ReceiptIssuer {

    private static final Logger log = LoggerFactory.getLogger(ReceiptIssuer.class);

    private final BillAccess bills;
    private final CompanySettingsService settings;
    private final UserAccountService users;
    private final ShopDirectory shops;
    private final CounterService counters;
    private final ReceiptRepository receipts;
    private final ReceiptQueries queries;
    private final ReceiptEmail email;
    private final JsonMapper json;

    public ReceiptIssuer(
            BillAccess bills,
            CompanySettingsService settings,
            UserAccountService users,
            ShopDirectory shops,
            CounterService counters,
            ReceiptRepository receipts,
            ReceiptQueries queries,
            ReceiptEmail email,
            JsonMapper json) {
        this.bills = bills;
        this.settings = settings;
        this.users = users;
        this.shops = shops;
        this.counters = counters;
        this.receipts = receipts;
        this.queries = queries;
        this.email = email;
        this.json = json;
    }

    // What issue() takes from the bill, and whether to mail it. Made by prepare().
    public record Draft(long billId, ReceiptSource bill, boolean mail) {}

    // Call after the bill is paid, before the sale is booked (before SalesLedger takes the shop's advisory lock).
    // Reads only; the mail limiter (Redis) is asked here so no lock of the shop is held while it answers (review I5-S
    // L4). Only the bill lock is held, which blocks no other bill.
    public Draft prepare(long companyId, long billId, long paymentId) {
        ReceiptSource bill = bills.receiptSource(companyId, billId);
        return new Draft(billId, bill, email.allowed(companyId, paymentId, bill.guestEmail()));
    }

    // Call after the sale is booked (after SalesLedger), with the draft of prepare(). Everything is read first; the
    // counter row is taken last and stays locked until commit, so concurrent confirms of one shop get 1..N with no gap
    // (BR-R2). A second active receipt of the bill hits uq_receipts_active_bill (ER-000-006, whole confirm rolls back).
    public String issue(long companyId, PaidPayment paid, Draft draft) {
        if (draft.billId() != paid.billId()) {
            throw new IllegalStateException(
                    "Receipt draft of bill " + draft.billId() + " used for bill " + paid.billId());
        }
        ReceiptSource bill = draft.bill();
        ReceiptShop shop = settings.receiptShop(companyId);
        String receivedBy = paid.confirmedByUserId() == null
                ? null
                : users.fullName(companyId, paid.confirmedByUserId()).orElse(null);
        ZoneId zone = shops.timezone(companyId);
        boolean mail = draft.mail();

        // The year of the shop's business day, not of UTC: a payment at 23:59 on 31 December Bangkok time belongs
        // to that year.
        int year = paid.businessDate().getYear();
        int n = counters.next(companyId, CounterService.Scope.RECEIPT, String.valueOf(year));
        String receiptNo = String.format(Locale.ROOT, "%04d-%06d", year, n);

        ReceiptSnapshot snapshot = snapshot(receiptNo, paid, bill, shop, receivedBy, zone);
        receipts.saveAndFlush(Receipt.issue(
                paid.billId(), paid.paymentId(), receiptNo, paid.paidAt(), json.writeValueAsString(snapshot)));
        if (mail) {
            email.enqueue(companyId, bill.guestEmail(), bill.locale(), shop.slug(), bill.publicToken(), zone, snapshot);
        }
        log.info("Receipt {} issued for payment {}", receiptNo, paid.paymentId());
        return receiptNo;
    }

    // BR-PM7: the receipt of a voided payment keeps its number and gets voided_at = the voidedAt of the payment.
    // A payment confirmed before Iteration 5 has no receipt; that is not an error.
    public Optional<String> voidFor(long companyId, long paymentId, Instant now) {
        Optional<String> receiptNo = queries.voidOfPayment(companyId, paymentId, now);
        if (receiptNo.isPresent()) {
            log.info("Receipt {} voided with payment {}", receiptNo.get(), paymentId);
        } else {
            log.info("Payment {} has no active receipt to void", paymentId);
        }
        return receiptNo;
    }

    private static ReceiptSnapshot snapshot(
            String receiptNo, PaidPayment paid, ReceiptSource bill, ReceiptShop shop, String receivedBy, ZoneId zone) {
        return new ReceiptSnapshot(
                ReceiptSnapshot.VERSION,
                receiptNo,
                paid.paidAt(),
                paid.businessDate(),
                zone.getId(),
                new ReceiptSnapshot.Shop(
                        shop.name(), shop.nameEn(), shop.phone(), shop.address(), shop.taxId(), shop.logoUrl()),
                new ReceiptSnapshot.Bill(bill.billType(), bill.queueNo(), bill.tableName()),
                bill.lines().stream()
                        .map(l -> new ReceiptSnapshot.Line(
                                l.name(),
                                l.nameEn(),
                                l.quantity(),
                                l.unitPriceSatang(),
                                l.optionsTotalSatang(),
                                l.lineTotalSatang(),
                                l.options().stream()
                                        .map(o -> new ReceiptSnapshot.Option(
                                                o.group(), o.name(), o.nameEn(), o.priceDeltaSatang()))
                                        .toList()))
                        .toList(),
                bill.subtotalSatang(),
                bill.discountSatang(),
                bill.pointsRedeemed(),
                bill.totalSatang(),
                new ReceiptSnapshot.Payment(
                        paid.method(),
                        paid.amountSatang(),
                        paid.cashReceivedSatang(),
                        paid.changeSatang(),
                        paid.paidAt(),
                        receivedBy),
                shop.footer(),
                bill.discounts().stream()
                        .map(d -> new ReceiptSnapshot.Discount(
                                d.kind(), d.label(), d.labelEn(), d.points(), d.amountSatang()))
                        .toList(),
                paid.pointsEarned());
    }
}
