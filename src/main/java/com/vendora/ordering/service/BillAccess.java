package com.vendora.ordering.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.TokenHasher;
import com.vendora.company.service.OrderingShop;
import com.vendora.company.service.ShopOrderingService;
import com.vendora.ordering.dto.BillView;
import com.vendora.ordering.entity.Bill;
import com.vendora.ordering.model.OrderActor;
import com.vendora.ordering.model.PayableBill;
import com.vendora.ordering.repository.BillRepository;
import com.vendora.ordering.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Bills for holders of a bill link. The repository is scoped by @TenantId, so a token used under the slug of
// another shop is a 404 like any unknown token. Also what the payment module uses instead of the repository.
@Service
public class BillAccess {

    private final BillRepository bills;
    private final OrderRepository orders;
    private final OrderViews views;
    private final ShopOrderingService shops;

    public BillAccess(BillRepository bills, OrderRepository orders, OrderViews views, ShopOrderingService shops) {
        this.bills = bills;
        this.orders = orders;
        this.views = views;
        this.shops = shops;
    }

    // A closed or unpublished shop still serves its existing bills; a suspended one does not.
    @Transactional(readOnly = true)
    public long requireId(long companyId, String billToken) {
        if (!TokenHasher.isPublicToken(billToken)) {
            throw notFound();
        }
        shops.requireNotSuspended(companyId);
        return bills.findIdByPublicToken(billToken).orElseThrow(BillAccess::notFound);
    }

    @Transactional(readOnly = true)
    public PayableBill get(long billId) {
        return bills.findRow(billId).map(BillAccess::toPayable).orElseThrow(BillAccess::notFound);
    }

    // The bill with its orders, oldest first.
    @Transactional(readOnly = true)
    public BillView view(long companyId, long billId, OrderActor actor) {
        OrderingShop shop = shops.requireNotSuspended(companyId);
        Bill bill = bills.findRow(billId).orElseThrow(BillAccess::notFound);
        return views.bill(shop, bill, views.orders(companyId, bill, orders.findByBill(billId), actor));
    }

    // Every change of a payment starts with this lock (design ITER3 §4.1). Nothing may have loaded the bill before
    // in the same transaction.
    @Transactional(propagation = Propagation.MANDATORY)
    public PayableBill lock(long billId) {
        return bills.lock(billId).map(BillAccess::toPayable).orElseThrow(BillAccess::notFound);
    }

    // Only after lock() in the same transaction.
    @Transactional(propagation = Propagation.MANDATORY)
    public void paymentSubmitted(long billId) {
        bills.lock(billId).orElseThrow(BillAccess::notFound).paymentSubmitted();
    }

    private static PayableBill toPayable(Bill b) {
        return new PayableBill(b.getId(), b.isOpen(), b.getPaymentStatus(), b.getTotalSatang());
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }
}
