package com.vendora.payment.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimitService;
import com.vendora.common.realtime.BillEvent;
import com.vendora.common.realtime.BillEvents;
import com.vendora.company.dto.PaymentSettingsDto;
import com.vendora.company.service.CompanySettingsService;
import com.vendora.ordering.dto.BillView;
import com.vendora.ordering.model.BillPaymentStatus;
import com.vendora.ordering.model.OrderActor;
import com.vendora.ordering.model.PayableBill;
import com.vendora.ordering.service.BillAccess;
import com.vendora.payment.dto.PaymentInstructionsDto;
import com.vendora.payment.entity.Payment;
import com.vendora.payment.model.PaymentMethod;
import com.vendora.payment.repository.PaymentQueries;
import com.vendora.payment.repository.PaymentRepository;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// How to pay a bill, and "I have paid" from the customer (3.3). Anyone with the bill link may do both; the shop
// still confirms the money itself.
@Service
public class BillPaymentService {

    private static final Logger log = LoggerFactory.getLogger(BillPaymentService.class);

    // created = false: the same request was sent before.
    public record Result(boolean created, BillView bill) {}

    private final BillAccess bills;
    private final PaymentRepository payments;
    private final PaymentQueries queries;
    private final CompanySettingsService settings;
    private final RateLimitService rateLimits;
    private final BillEvents events;

    public BillPaymentService(
            BillAccess bills,
            PaymentRepository payments,
            PaymentQueries queries,
            CompanySettingsService settings,
            RateLimitService rateLimits,
            BillEvents events) {
        this.bills = bills;
        this.payments = payments;
        this.queries = queries;
        this.settings = settings;
        this.rateLimits = rateLimits;
        this.events = events;
    }

    // The only public response with account details, so a bill that cannot be paid any more does not show them.
    @Transactional(readOnly = true)
    public PaymentInstructionsDto instructions(long companyId, String billToken, String methodName) {
        PaymentMethod method = transfer(methodName);
        PayableBill bill = bills.get(bills.requireId(companyId, billToken));
        if (!bill.open()) {
            throw new BusinessException(ErrorCode.BILL_NOT_OPEN);
        }
        PaymentSettingsDto account = enabled(companyId, method);
        requireAmount(bill);
        long amount = bill.totalSatang();
        return method == PaymentMethod.PROMPTPAY
                ? new PaymentInstructionsDto(
                        method.name(),
                        amount,
                        PromptPay.payload(account.promptpayId(), amount),
                        null,
                        null,
                        account.promptpayAccountName(),
                        null)
                : new PaymentInstructionsDto(
                        method.name(),
                        amount,
                        null,
                        account.bankCode(),
                        account.bankName(),
                        account.bankAccountName(),
                        account.bankAccountNo());
    }

    // Lock order of the system: idempotency key, then bill.
    @Transactional
    public Result submit(long companyId, OrderActor actor, String billToken, UUID idempotencyKey, String methodName) {
        PaymentMethod method = transfer(methodName);
        long billId = bills.requireId(companyId, billToken);
        queries.lockIdempotencyKey(companyId, idempotencyKey);
        Payment earlier = payments.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (earlier != null) {
            if (earlier.getBillId() != billId || earlier.getMethod() != method) {
                throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
            }
            return new Result(false, bills.view(companyId, billId, actor));
        }
        rateLimits.consume(RateLimitRule.PAYMENT_SUBMIT, companyId + ":" + billId);
        enabled(companyId, method);

        PayableBill bill = bills.lock(billId);
        if (!bill.open()) {
            throw new BusinessException(ErrorCode.BILL_NOT_OPEN);
        }
        if (bill.paymentStatus() != BillPaymentStatus.UNPAID) {
            throw new BusinessException(ErrorCode.PAYMENT_ALREADY_ACTIVE);
        }
        requireAmount(bill);
        Payment payment = payments.saveAndFlush(
                Payment.submitted(billId, method, bill.totalSatang(), actor.type(), idempotencyKey));
        bills.paymentSubmitted(billId);
        events.publishAfterCommit(companyId, billId, BillEvent.Type.PAYMENT_SUBMITTED);
        log.info("Payment {} submitted for bill {}", payment.getId(), billId);
        return new Result(true, bills.view(companyId, billId, actor));
    }

    private PaymentSettingsDto enabled(long companyId, PaymentMethod method) {
        PaymentSettingsDto account = settings.payment(companyId);
        if (!account.enabledMethods().contains(method.name())) {
            throw new BusinessException(ErrorCode.PAYMENT_METHOD_DISABLED);
        }
        return account;
    }

    private static void requireAmount(PayableBill bill) {
        if (bill.totalSatang() <= 0) {
            throw new BusinessException(ErrorCode.NOTHING_TO_PAY);
        }
    }

    private static PaymentMethod transfer(String name) {
        return PaymentMethod.transferOf(name)
                .orElseThrow(() ->
                        new InvalidFieldsException(List.of(new InvalidField("method", "Pattern", "validation.oneOf"))));
    }
}
