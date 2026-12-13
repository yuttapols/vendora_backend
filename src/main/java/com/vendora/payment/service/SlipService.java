package com.vendora.payment.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimitService;
import com.vendora.common.realtime.BillEvent;
import com.vendora.common.realtime.BillEvents;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.company.service.ShopOrderingService;
import com.vendora.image.service.ImageService;
import com.vendora.ordering.service.BillAccess;
import com.vendora.payment.entity.Payment;
import com.vendora.payment.model.PaymentStatus;
import com.vendora.payment.repository.PaymentRepository;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

// Slip of a payment the shop has not answered yet. A slip shows a name, part of an account number and a time, so
// no public endpoint gives it back: a customer only learns that there is one (design ITER3 §6.2).
// Not transactional: ImageService uploads first, outside any transaction, then opens one around the attach step.
@Service
public class SlipService {

    private final BillAccess bills;
    private final PaymentRepository payments;
    private final ShopOrderingService shops;
    private final ImageService images;
    private final RateLimitService rateLimits;
    private final BillEvents events;
    private final Clock clock;

    public SlipService(
            BillAccess bills,
            PaymentRepository payments,
            ShopOrderingService shops,
            ImageService images,
            RateLimitService rateLimits,
            BillEvents events,
            Clock clock) {
        this.bills = bills;
        this.payments = payments;
        this.shops = shops;
        this.images = images;
        this.rateLimits = rateLimits;
        this.events = events;
        this.clock = clock;
    }

    // Runs before the body is read, so only a real pending payment can make the server take a file.
    public void admit(long companyId, String billToken, long paymentId) {
        long billId = bills.requireId(companyId, billToken);
        rateLimits.consume(RateLimitRule.SLIP_UPLOAD, companyId + ":" + billId);
        check(companyId, billId, paymentId);
    }

    // customer is null for a guest. Returns the id of the bill.
    public long attach(
            long companyId, CurrentPrincipal customer, String billToken, long paymentId, MultipartFile file) {
        long billId = bills.requireId(companyId, billToken);
        check(companyId, billId, paymentId);
        images.replaceSlip(companyId, customer, file, imageId -> {
            // Checked again under the lock: the order may have been cancelled during the upload. Throwing here
            // makes ImageService delete the file it just uploaded.
            if (!bills.lock(billId).open()) {
                throw new BusinessException(ErrorCode.BILL_NOT_OPEN);
            }
            Long old = pending(billId, paymentId).changeSlip(imageId, clock.instant());
            payments.flush();
            events.publishAfterCommit(companyId, billId, BillEvent.Type.PAYMENT_SUBMITTED);
            return old;
        });
        return billId;
    }

    private void check(long companyId, long billId, long paymentId) {
        pending(billId, paymentId);
        if (!bills.get(billId).open()) {
            throw new BusinessException(ErrorCode.BILL_NOT_OPEN);
        }
        if (!shops.requireNotSuspended(companyId).slipUploadEnabled()) {
            throw new BusinessException(ErrorCode.SLIP_NOT_ALLOWED);
        }
    }

    private Payment pending(long billId, long paymentId) {
        Payment payment = payments.findByIdAndBillId(paymentId, billId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new BusinessException(ErrorCode.PAYMENT_INVALID_STATUS);
        }
        return payment;
    }
}
