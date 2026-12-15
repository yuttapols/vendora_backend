package com.vendora.payment.service;

import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.realtime.BillEvent;
import com.vendora.common.realtime.BillEvents;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.tenant.ShopDirectory;
import com.vendora.company.service.CompanySettingsService;
import com.vendora.ordering.model.BillPaymentStatus;
import com.vendora.ordering.model.PayableBill;
import com.vendora.ordering.service.BillAccess;
import com.vendora.payment.dto.AdminBill;
import com.vendora.payment.dto.AdminPaymentRow;
import com.vendora.payment.entity.Payment;
import com.vendora.payment.model.PaymentMethod;
import com.vendora.payment.model.PaymentStatus;
import com.vendora.payment.repository.PaymentQueries;
import com.vendora.payment.repository.PaymentRepository;
import com.vendora.receipt.model.PaidPayment;
import com.vendora.receipt.service.ReceiptIssuer;
import com.vendora.report.service.SalesLedger;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Every change of a payment by the staff (design ITER4 §3.1-3.2, BR-PM1-8). Lock order of the system:
// idempotency key, bill, payment, then the sales ledger (advisory lock of the shop, daily rows), then the receipt
// counter row and the receipt (design ITER5 §3.2). The bill is locked before the payment is loaded, so two staff
// pressing at the same time take turns and the second one sees the new version (ER-000-005) or the new status
// (ER-005-001), never a 500.
@Service
@Transactional
public class PaymentConfirmation {

    private static final Logger log = LoggerFactory.getLogger(PaymentConfirmation.class);
    private static final String ADMIN = "ADMIN_COMPANY";

    // created = false: the same request was sent before.
    public record Result(boolean created, AdminBill bill) {}

    private record Locked(PayableBill bill, Payment payment) {}

    private final BillAccess bills;
    private final PaymentRepository payments;
    private final PaymentQueries queries;
    private final AdminPaymentService views;
    private final CompanySettingsService settings;
    private final ShopDirectory shops;
    private final SalesLedger ledger;
    private final ReceiptIssuer receipts;
    private final AuditLogService audit;
    private final BillEvents events;
    private final Clock clock;

    public PaymentConfirmation(
            BillAccess bills,
            PaymentRepository payments,
            PaymentQueries queries,
            AdminPaymentService views,
            CompanySettingsService settings,
            ShopDirectory shops,
            SalesLedger ledger,
            ReceiptIssuer receipts,
            AuditLogService audit,
            BillEvents events,
            Clock clock) {
        this.bills = bills;
        this.payments = payments;
        this.queries = queries;
        this.views = views;
        this.settings = settings;
        this.shops = shops;
        this.ledger = ledger;
        this.receipts = receipts;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    // PENDING -> PAID; closes the bill and adds the sale to the day it is confirmed (BR-PM4-5).
    public AdminPaymentRow confirm(long companyId, CurrentPrincipal staff, long paymentId, int version) {
        Locked locked = lock(paymentId, version, PaymentStatus.PENDING);
        Payment payment = locked.payment();
        PayableBill bill = locked.bill();
        // Cannot happen: a PENDING payment blocks new rounds and a cancel rejects it. Refuse rather than book a
        // sale that does not match the bill.
        if (!bill.open() || payment.getAmountSatang() != bill.totalSatang()) {
            log.error(
                    "Payment {} of bill {} does not match the bill (open={}); not confirmed",
                    payment.getId(),
                    bill.id(),
                    bill.open());
            throw new BusinessException(ErrorCode.DATA_CONFLICT);
        }
        Instant now = clock.instant();
        LocalDate day = LocalDate.ofInstant(now, shops.timezone(companyId));
        payment.confirm(staff.id(), now, day);
        String receiptNo = settle(companyId, staff.id(), bill.id(), payment, now);
        audit.record(
                AuditAction.PAYMENT_CONFIRMED,
                companyId,
                "PAYMENT",
                payment.getId(),
                Map.of(
                        "method",
                        payment.getMethod().name(),
                        "amountSatang",
                        payment.getAmountSatang(),
                        "receiptNo",
                        receiptNo));
        events.publishAfterCommit(companyId, bill.id(), BillEvent.Type.PAYMENT_CONFIRMED);
        log.info("Payment {} confirmed for bill {}", payment.getId(), bill.id());
        return row(companyId, staff, paymentId);
    }

    // PENDING -> REJECTED; the bill stays OPEN and can be paid again. The slip stays as evidence for a refund.
    public AdminPaymentRow reject(long companyId, CurrentPrincipal staff, long paymentId, int version, String reason) {
        Locked locked = lock(paymentId, version, PaymentStatus.PENDING);
        Payment payment = locked.payment();
        payment.reject(requireReason(reason), staff.id(), clock.instant());
        bills.paymentRejected(locked.bill().id());
        audit.record(
                AuditAction.PAYMENT_REJECTED,
                companyId,
                "PAYMENT",
                payment.getId(),
                Map.of("method", payment.getMethod().name(), "amountSatang", payment.getAmountSatang()));
        events.publishAfterCommit(companyId, locked.bill().id(), BillEvent.Type.PAYMENT_REJECTED);
        log.info(
                "Payment {} rejected for bill {}",
                payment.getId(),
                locked.bill().id());
        return row(companyId, staff, paymentId);
    }

    // PAID -> VOIDED, owner only (BR-PM7). The bill opens again and the sale is taken back from the day it was
    // confirmed, not today (design ITER4 Q1).
    public AdminPaymentRow voidPaid(
            long companyId, CurrentPrincipal staff, long paymentId, int version, String reason) {
        // Also on the controller; repeated here because money goes back.
        if (!ADMIN.equals(staff.role())) {
            throw new AccessDeniedException("Only the shop owner may void a payment");
        }
        String why = requireReason(reason);
        Locked locked = lock(paymentId, version, PaymentStatus.PAID);
        Payment payment = locked.payment();
        PayableBill bill = locked.bill();
        // A table that already has a new bill cannot get the old one back (uq_bills_open_table is the last guard).
        if (bill.isTable() && bills.hasOtherOpenBill(companyId, bill.tableId(), bill.id())) {
            throw new BusinessException(ErrorCode.TABLE_HAS_OPEN_BILL);
        }
        Instant now = clock.instant();
        payment.voidPaid(why, staff.id(), now);
        bills.reopen(bill.id());
        ledger.apply(
                companyId,
                bill.id(),
                payment.getBusinessDate(),
                payment.getMethod().name(),
                payment.getAmountSatang(),
                -1);
        // The receipt keeps its number and gets the same voided_at as the payment (BR-PM7, design ITER5 §3.1).
        Optional<String> receiptNo = receipts.voidFor(companyId, payment.getId(), now);
        // Iteration 6: take back the points earned. Same transaction (BR-PM7).
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("amountSatang", payment.getAmountSatang());
        detail.put("businessDate", payment.getBusinessDate().toString());
        detail.put("reason", why);
        receiptNo.ifPresent(no -> detail.put("receiptNo", no));
        audit.record(AuditAction.PAYMENT_VOIDED, companyId, "PAYMENT", payment.getId(), detail);
        events.publishAfterCommit(companyId, bill.id(), BillEvent.Type.PAYMENT_VOIDED);
        log.info("Payment {} voided for bill {}", payment.getId(), bill.id());
        return row(companyId, staff, paymentId);
    }

    // BR-PM3: cash is PAID at once. A PENDING transfer is never rejected for the staff: the customer may really
    // have paid it (design ITER4 Q4).
    public Result cash(long companyId, CurrentPrincipal staff, long billId, UUID idempotencyKey, long cashReceived) {
        queries.lockIdempotencyKey(companyId, idempotencyKey);
        Payment earlier = payments.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (earlier != null) {
            if (earlier.getBillId() != billId
                    || earlier.getMethod() != PaymentMethod.CASH
                    || !Long.valueOf(cashReceived).equals(earlier.getCashReceivedSatang())) {
                throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
            }
            return new Result(false, views.bill(companyId, staff, billId));
        }
        PayableBill bill = lockPayable(billId, PaymentMethod.CASH, companyId);
        if (cashReceived < bill.totalSatang()) {
            throw new BusinessException(ErrorCode.CASH_INSUFFICIENT);
        }
        Instant now = clock.instant();
        LocalDate day = LocalDate.ofInstant(now, shops.timezone(companyId));
        Payment payment = payments.saveAndFlush(
                Payment.cash(billId, bill.totalSatang(), cashReceived, staff.id(), now, day, idempotencyKey));
        String receiptNo = settle(companyId, staff.id(), billId, payment, now);
        audit.record(
                AuditAction.CASH_RECEIVED,
                companyId,
                "PAYMENT",
                payment.getId(),
                Map.of(
                        "amountSatang",
                        payment.getAmountSatang(),
                        "cashReceivedSatang",
                        cashReceived,
                        "receiptNo",
                        receiptNo));
        events.publishAfterCommit(companyId, billId, BillEvent.Type.PAYMENT_CONFIRMED);
        log.info("Cash payment {} taken for bill {}", payment.getId(), billId);
        payments.flush();
        return new Result(true, views.bill(companyId, staff, billId));
    }

    // P8: the staff records a transfer for a customer who cannot do it on the phone. No customer rate limit.
    public Result submitForCustomer(
            long companyId, CurrentPrincipal staff, long billId, UUID idempotencyKey, String methodName) {
        PaymentMethod method = PaymentMethod.transferOf(methodName)
                .orElseThrow(() ->
                        new InvalidFieldsException(List.of(new InvalidField("method", "Pattern", "validation.oneOf"))));
        queries.lockIdempotencyKey(companyId, idempotencyKey);
        Payment earlier = payments.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (earlier != null) {
            if (earlier.getBillId() != billId || earlier.getMethod() != method) {
                throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
            }
            return new Result(false, views.bill(companyId, staff, billId));
        }
        PayableBill bill = lockPayable(billId, method, companyId);
        Payment payment = payments.saveAndFlush(
                Payment.submittedByStaff(billId, method, bill.totalSatang(), staff.id(), idempotencyKey));
        bills.paymentSubmitted(billId);
        events.publishAfterCommit(companyId, billId, BillEvent.Type.PAYMENT_SUBMITTED);
        log.info("Payment {} submitted by staff for bill {}", payment.getId(), billId);
        payments.flush();
        return new Result(true, views.bill(companyId, staff, billId));
    }

    // Checks of design ITER4 §3.2 step 2, in that order, under the lock of the bill.
    private PayableBill lockPayable(long billId, PaymentMethod method, long companyId) {
        PayableBill bill = bills.lock(billId);
        if (!bill.open()) {
            throw new BusinessException(ErrorCode.BILL_NOT_OPEN);
        }
        if (bill.paymentStatus() != BillPaymentStatus.UNPAID) {
            throw new BusinessException(ErrorCode.PAYMENT_ALREADY_ACTIVE);
        }
        if (bill.totalSatang() <= 0) {
            throw new BusinessException(ErrorCode.NOTHING_TO_PAY);
        }
        if (!settings.payment(companyId).enabledMethods().contains(method.name())) {
            throw new BusinessException(ErrorCode.PAYMENT_METHOD_DISABLED);
        }
        return bill;
    }

    // A payment that becomes PAID: close the bill, book the sale and issue the receipt in this transaction (BR-PM5).
    // The receipt comes last: its counter row is the last lock taken (design ITER5 §3.2). The receipt is prepared
    // before the ledger, so the mail limiter is not asked under the shop's advisory lock (review I5-S L4). Returns
    // the receipt number.
    private String settle(long companyId, long staffId, long billId, Payment payment, Instant now) {
        bills.paid(billId, now);
        ReceiptIssuer.Draft draft = receipts.prepare(companyId, billId, payment.getId());
        ledger.apply(
                companyId,
                billId,
                payment.getBusinessDate(),
                payment.getMethod().name(),
                payment.getAmountSatang(),
                1);
        String receiptNo = receipts.issue(
                companyId,
                new PaidPayment(
                        payment.getId(),
                        billId,
                        payment.getMethod().name(),
                        payment.getAmountSatang(),
                        payment.getCashReceivedSatang(),
                        payment.getChangeSatang(),
                        now,
                        payment.getBusinessDate(),
                        staffId),
                draft);
        // Iteration 6: earn points here. Same transaction (BR-PM5).
        return receiptNo;
    }

    // The bill id without loading the payment, then the bill lock, then the payment under lock (design §3.1).
    private Locked lock(long paymentId, int version, PaymentStatus required) {
        long billId = payments.findBillIdById(paymentId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        PayableBill bill = bills.lock(billId);
        Payment payment = payments.lockByIdAndBillId(paymentId, billId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (payment.getVersion() != version) {
            throw new BusinessException(ErrorCode.CONCURRENT_UPDATE);
        }
        if (payment.getStatus() != required) {
            throw new BusinessException(ErrorCode.PAYMENT_INVALID_STATUS);
        }
        return new Locked(bill, payment);
    }

    // The DTO trims; a reason of only spaces arrives as null.
    private static String requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new InvalidFieldsException(List.of(new InvalidField("reason", "NotBlank", "validation.required")));
        }
        return reason;
    }

    // Flushed first, so the row read with SQL has the new status and the version the client must send next.
    private AdminPaymentRow row(long companyId, CurrentPrincipal staff, long paymentId) {
        payments.flush();
        return views.detail(companyId, staff, paymentId);
    }
}
