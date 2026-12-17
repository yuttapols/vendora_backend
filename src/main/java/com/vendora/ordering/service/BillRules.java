package com.vendora.ordering.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.ordering.entity.Bill;
import com.vendora.ordering.model.BillPaymentStatus;

// Design ITER6 §3.3: the discount, the points and the member of a bill change only while it is OPEN and UNPAID.
// Checked on the bill the caller has locked.
final class BillRules {

    private BillRules() {}

    static void requireChangeable(Bill bill) {
        if (!bill.isOpen() || bill.getPaymentStatus() == BillPaymentStatus.PAID) {
            throw new BusinessException(ErrorCode.BILL_NOT_OPEN);
        }
        // BR-TB1: the amount of a PENDING payment must stay the total of the bill.
        if (bill.getPaymentStatus() == BillPaymentStatus.PENDING) {
            throw new BusinessException(ErrorCode.BILL_PAYMENT_IN_PROGRESS);
        }
    }

    // The version the staff saw (ER-000-005 when someone changed the bill since).
    static void requireVersion(Bill bill, int version) {
        if (bill.getVersion() != version) {
            throw new BusinessException(ErrorCode.CONCURRENT_UPDATE);
        }
    }

    // What the points may take off: the subtotal after the promotion and the special discount (design §3.2).
    static long afterManual(Bill bill) {
        return bill.getSubtotalSatang() - bill.getPromoDiscountSatang() - bill.getManualDiscountSatang();
    }
}
