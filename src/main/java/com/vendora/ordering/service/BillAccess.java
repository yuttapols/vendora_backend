package com.vendora.ordering.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.TokenHasher;
import com.vendora.company.service.OrderingShop;
import com.vendora.company.service.ShopOrderingService;
import com.vendora.ordering.dto.AdminBillView;
import com.vendora.ordering.dto.AdminOrderRow;
import com.vendora.ordering.dto.BillView;
import com.vendora.ordering.dto.OrderItemDto;
import com.vendora.ordering.entity.Bill;
import com.vendora.ordering.entity.Order;
import com.vendora.ordering.model.OrderActor;
import com.vendora.ordering.model.OrderStatus;
import com.vendora.ordering.model.PayableBill;
import com.vendora.ordering.model.ReceiptSource;
import com.vendora.ordering.repository.BillRepository;
import com.vendora.ordering.repository.OrderItemRepository;
import com.vendora.ordering.repository.OrderItemRepository.StoredItem;
import com.vendora.ordering.repository.OrderRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Bills for holders of a bill link. The repository is scoped by @TenantId, so a token used under the slug of
// another shop is a 404 like any unknown token. Also what the payment module uses instead of the repository.
@Service
public class BillAccess {

    private final BillRepository bills;
    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final OrderViews views;
    private final ShopOrderingService shops;

    public BillAccess(
            BillRepository bills,
            OrderRepository orders,
            OrderItemRepository items,
            OrderViews views,
            ShopOrderingService shops) {
        this.bills = bills;
        this.orders = orders;
        this.items = items;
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

    // The bill for the back office with every order and its dishes, oldest first; no payments (design ITER4 §1).
    // Inside a transaction that changed the bill, call it after the change: it reads the same managed row.
    @Transactional(readOnly = true)
    public AdminBillView adminView(long companyId, long billId) {
        Bill bill = bills.findRow(billId).orElseThrow(BillAccess::notFound);
        List<Order> ofBill = orders.findByBill(billId);
        Map<Long, List<StoredItem>> lines =
                items.ofOrders(companyId, ofBill.stream().map(Order::getId).toList());
        String tableName = views.tableName(bill.getTableId());
        List<AdminOrderRow> rows = ofBill.stream()
                .map(o -> {
                    List<OrderItemDto> dishes = OrderViews.items(lines.getOrDefault(o.getId(), List.of()));
                    return new AdminOrderRow(
                            o.getId(),
                            o.getVersion(),
                            o.getBillId(),
                            o.getChannel().name(),
                            o.getQueueNo(),
                            tableName,
                            o.getRoundNo(),
                            o.getStatus().name(),
                            o.getGuestName(),
                            o.getSubtotalSatang(),
                            dishes.stream().mapToInt(OrderItemDto::quantity).sum(),
                            bill.getPaymentStatus().name(),
                            bill.getPreferredPaymentMethod(),
                            o.getPlacedAt(),
                            o.getAcceptedAt(),
                            o.getReadyAt(),
                            o.getFinishedAt(),
                            o.getNote(),
                            dishes);
                })
                .toList();
        return new AdminBillView(
                bill.getId(),
                bill.getVersion(),
                bill.getBillType().name(),
                bill.getTableId(),
                tableName,
                bill.getStatus().name(),
                bill.getPaymentStatus().name(),
                bill.getPreferredPaymentMethod(),
                bill.getSubtotalSatang(),
                bill.getDiscountSatang(),
                bill.getTotalSatang(),
                bill.getOpenedAt(),
                bill.getBillRequestedAt(),
                bill.getPaidAt(),
                bill.getClosedAt(),
                bill.getVoidReason(),
                rows,
                OrderViews.discounts(bill),
                bill.getCustomerId(),
                bill.getManualDiscountType() == null
                        ? null
                        : new AdminBillView.Manual(
                                bill.getManualDiscountType().name(),
                                bill.getManualDiscountValue(),
                                bill.getManualDiscountReason(),
                                bill.getManualDiscountByUserId(),
                                bill.getManualDiscountAt()));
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

    // Only after lock() in the same transaction. Closes the bill (BR-PM5).
    @Transactional(propagation = Propagation.MANDATORY)
    public void paid(long billId, Instant now) {
        bills.lock(billId).orElseThrow(BillAccess::notFound).paid(now);
    }

    // Only after lock() in the same transaction. The bill stays OPEN.
    @Transactional(propagation = Propagation.MANDATORY)
    public void paymentRejected(long billId) {
        bills.lock(billId).orElseThrow(BillAccess::notFound).paymentRejected();
    }

    // Only after lock() in the same transaction. Flushed here so uq_bills_open_table, the last guard against a
    // second open bill of a table, fails inside the request (ER-004-008).
    @Transactional(propagation = Propagation.MANDATORY)
    public void reopen(long billId) {
        bills.lock(billId).orElseThrow(BillAccess::notFound).reopen();
        bills.flush();
    }

    // Design ITER5 §1: what goes on the receipt, read after paid() in the same transaction (the managed, locked
    // row). Three queries however many orders. guestEmail and locale come from the first order that has an email.
    @Transactional(propagation = Propagation.MANDATORY)
    public ReceiptSource receiptSource(long companyId, long billId) {
        Bill bill = bills.findRow(billId).orElseThrow(BillAccess::notFound);
        List<Order> ofBill = orders.findByBill(billId);
        List<Order> served = ofBill.stream()
                .filter(o -> o.getStatus() != OrderStatus.CANCELLED)
                .toList();
        Map<Long, List<StoredItem>> lines =
                items.ofOrders(companyId, served.stream().map(Order::getId).toList());
        List<ReceiptSource.Line> receiptLines = served.stream()
                .flatMap(o -> lines.getOrDefault(o.getId(), List.of()).stream())
                .map(BillAccess::receiptLine)
                .toList();
        String queueNo = ofBill.stream()
                .map(Order::getQueueNo)
                .filter(q -> q != null)
                .findFirst()
                .orElse(null);
        Order withEmail = ofBill.stream()
                .filter(o -> o.getGuestEmail() != null)
                .findFirst()
                .orElse(null);
        return new ReceiptSource(
                bill.getBillType().name(),
                bill.getPublicToken(),
                queueNo,
                views.tableName(bill.getTableId()),
                bill.getSubtotalSatang(),
                bill.getDiscountSatang(),
                bill.getPointsRedeemed(),
                bill.getTotalSatang(),
                bill.getPromoDiscountSatang(),
                // Phase 2 (I6-D): the promotion names from bill.getPromoSnapshot().
                null,
                null,
                bill.getManualDiscountSatang(),
                bill.getPointsDiscountSatang(),
                receiptLines,
                withEmail == null ? null : withEmail.getGuestEmail(),
                withEmail == null ? null : withEmail.getLocale());
    }

    // companyId is the current tenant, which scopes the repository.
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean hasOtherOpenBill(long companyId, long tableId, long billId) {
        return bills.existsOtherOpenOfTable(tableId, billId);
    }

    // No note: it is text typed by the customer (design ITER5 §2 rule 4). No full price before a discount.
    private static ReceiptSource.Line receiptLine(StoredItem i) {
        return new ReceiptSource.Line(
                i.name(),
                i.nameEn(),
                i.quantity(),
                i.unitPriceSatang(),
                i.optionsTotalSatang(),
                i.lineTotalSatang(),
                i.options().stream()
                        .map(o -> new ReceiptSource.Option(o.groupName(), o.name(), o.nameEn(), o.priceDeltaSatang()))
                        .toList());
    }

    private static PayableBill toPayable(Bill b) {
        return new PayableBill(
                b.getId(),
                b.isOpen(),
                b.getPaymentStatus(),
                b.getSubtotalSatang(),
                b.getTotalSatang(),
                b.getBillType().name(),
                b.getTableId(),
                b.getCustomerId(),
                b.getPointsRedeemed());
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }
}
