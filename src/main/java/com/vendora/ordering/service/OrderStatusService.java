package com.vendora.ordering.service;

import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.i18n.Messages;
import com.vendora.common.i18n.SupportedLocales;
import com.vendora.common.realtime.BillEvent;
import com.vendora.common.realtime.BillEvents;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.TokenHasher;
import com.vendora.company.service.ShopOrderingService;
import com.vendora.inventory.service.OrderStock;
import com.vendora.ordering.dto.AdminOrderDto;
import com.vendora.ordering.entity.Bill;
import com.vendora.ordering.entity.Order;
import com.vendora.ordering.model.BillPaymentStatus;
import com.vendora.ordering.model.OrderActor;
import com.vendora.ordering.model.OrderChannel;
import com.vendora.ordering.model.OrderStatus;
import com.vendora.ordering.repository.BillRepository;
import com.vendora.ordering.repository.OrderItemRepository;
import com.vendora.ordering.repository.OrderRepository;
import com.vendora.ordering.repository.OrderRepository.Ref;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Every change of an order's status (design ITER3 §4.4). Locks the bill, then the order, then products, so a
// payment, a cancel and an accept of the same order take turns.
@Service
@Transactional
public class OrderStatusService {

    private record Locked(Bill bill, Order order) {}

    private final OrderRepository orders;
    private final BillRepository bills;
    private final OrderItemRepository items;
    private final OrderStock stock;
    private final BillPayments payments;
    private final BillDiscounts discounts;
    private final ShopOrderingService shops;
    private final AdminOrderService admin;
    private final AuditLogService audit;
    private final BillEvents events;
    private final Messages messages;
    private final Clock clock;

    public OrderStatusService(
            OrderRepository orders,
            BillRepository bills,
            OrderItemRepository items,
            OrderStock stock,
            BillPayments payments,
            BillDiscounts discounts,
            ShopOrderingService shops,
            AdminOrderService admin,
            AuditLogService audit,
            BillEvents events,
            Messages messages,
            Clock clock) {
        this.orders = orders;
        this.bills = bills;
        this.items = items;
        this.stock = stock;
        this.payments = payments;
        this.discounts = discounts;
        this.shops = shops;
        this.admin = admin;
        this.audit = audit;
        this.events = events;
        this.messages = messages;
        this.clock = clock;
    }

    public AdminOrderDto accept(long companyId, CurrentPrincipal staff, long orderId, int version) {
        Locked locked = lock(orderId, version);
        Order order = locked.order();
        requireStatus(order.getStatus() == OrderStatus.PLACED);
        stock.deduct(companyId, orderId, staff.id(), items.quantities(companyId, orderId));
        order.accept(staff.id(), clock.instant());
        return changed(companyId, staff, locked);
    }

    public AdminOrderDto ready(long companyId, CurrentPrincipal staff, long orderId, int version) {
        Locked locked = lock(orderId, version);
        Order order = locked.order();
        requireStatus(order.getChannel() == OrderChannel.QUEUE && order.getStatus() == OrderStatus.PREPARING);
        order.ready(clock.instant());
        return changed(companyId, staff, locked);
    }

    // BR-QA2. A bill with nothing on it (subtotal 0) never becomes PAID (design ITER3 Q9). A bill whose discounts
    // cover it is closed with a payment NONE (design ITER6 §4.4), so it is PAID like any other.
    public AdminOrderDto complete(long companyId, CurrentPrincipal staff, long orderId, int version) {
        Locked locked = lock(orderId, version);
        Order order = locked.order();
        requireStatus(order.getChannel() == OrderChannel.QUEUE && order.getStatus() == OrderStatus.READY);
        Bill bill = locked.bill();
        if (bill.getSubtotalSatang() > 0 && bill.getPaymentStatus() != BillPaymentStatus.PAID) {
            throw new BusinessException(ErrorCode.BILL_NOT_PAID);
        }
        order.finish(OrderStatus.COMPLETED, clock.instant());
        return changed(companyId, staff, locked);
    }

    public AdminOrderDto serve(long companyId, CurrentPrincipal staff, long orderId, int version) {
        Locked locked = lock(orderId, version);
        Order order = locked.order();
        requireStatus(order.getChannel() == OrderChannel.TABLE && order.getStatus() == OrderStatus.PREPARING);
        order.finish(OrderStatus.SERVED, clock.instant());
        return changed(companyId, staff, locked);
    }

    public AdminOrderDto cancel(long companyId, CurrentPrincipal staff, long orderId, int version, String reason) {
        Locked locked = lock(orderId, version);
        OrderStatus from = locked.order().getStatus();
        requireStatus(from == OrderStatus.PLACED || from == OrderStatus.PREPARING);
        cancel(companyId, locked, reason, staff.id());
        audit.record(AuditAction.ORDER_CANCELLED, companyId, "ORDER", orderId, Map.of("from", from.name()));
        return changed(companyId, staff, locked);
    }

    // Frees a table whose bill will not be paid. Served and completed orders keep their status and their stock.
    public void voidBill(long companyId, CurrentPrincipal staff, long billId, String reason) {
        Bill bill = bills.lock(billId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        requireCancellable(bill);
        Instant now = clock.instant();
        List<Order> unfinished =
                orders.lockOfBill(billId).stream().filter(o -> !o.isFinal()).toList();
        stock.restore(companyId, unfinished.stream().map(Order::getId).toList(), staff.id());
        unfinished.forEach(o -> o.cancel(reason, staff.id(), now));
        rejectPending(companyId, bill, reason, staff.id());
        int pointsReturned = bill.getPointsRedeemed();
        discounts.returnPointsOfVoidedBill(companyId, bill);
        bill.cancel(reason, now);
        audit.record(
                AuditAction.BILL_VOIDED,
                companyId,
                "BILL",
                billId,
                Map.of(
                        "cancelledOrders",
                        unfinished.size(),
                        "totalSatang",
                        bill.getTotalSatang(),
                        "pointsReturned",
                        pointsReturned));
        publish(companyId, bill, BillEvent.Type.BILL_CLOSED);
    }

    // BR-QA1. Someone else's order is "not found", so a forwarded link does not tell more than it shows.
    public void cancelByCustomer(long companyId, OrderActor actor, String orderToken) {
        if (!TokenHasher.isPublicToken(orderToken)) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        shops.requireNotSuspended(companyId);
        Locked locked = lock(
                orders.findRefByPublicToken(orderToken).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND)));
        Order order = locked.order();
        if (!actor.owns(order.getCustomerId(), order.getGuestId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        requireStatus(order.getStatus() == OrderStatus.PLACED);
        cancel(companyId, locked, null, null);
        publish(companyId, locked.bill(), BillEvent.Type.ORDER_STATUS_CHANGED);
    }

    private void cancel(long companyId, Locked locked, String reason, Long staffId) {
        Bill bill = locked.bill();
        Order order = locked.order();
        requireCancellable(bill);
        Instant now = clock.instant();
        if (order.isStockDeducted()) {
            stock.restore(companyId, List.of(order.getId()), staffId);
        }
        order.cancel(reason, staffId, now);
        String cancelled =
                messages.in(SupportedLocales.fromTag(order.getLocale()), "payment.rejectReason.orderCancelled");
        rejectPending(companyId, bill, cancelled, staffId);
        if (order.getChannel() == OrderChannel.QUEUE) {
            // Design ITER6 §4.5: the points redeemed on the bill go back before it is voided.
            discounts.returnPointsOfVoidedBill(companyId, bill);
            bill.cancel(reason == null ? cancelled : reason, now);
            publish(companyId, bill, BillEvent.Type.BILL_CLOSED);
        } else {
            // The query flushes the cancelled order first, so it is no longer in the sum. Points worth more than
            // what is left go back whole; a requested bill left at 0 closes (design ITER6 §3.3, §5.4).
            bill.changeSubtotal(orders.sumOfBill(bill.getId()));
            discounts.refresh(companyId, bill, now, BillDiscounts.Cause.ORDER_CANCELLED, staffId);
        }
    }

    // BR-QA3: a paid bill must have its payment voided first, and that gives the money back.
    private static void requireCancellable(Bill bill) {
        if (!bill.isOpen() || bill.getPaymentStatus() == BillPaymentStatus.PAID) {
            throw new BusinessException(ErrorCode.BILL_NOT_OPEN);
        }
    }

    private void rejectPending(long companyId, Bill bill, String reason, Long staffId) {
        if (bill.getPaymentStatus() == BillPaymentStatus.PENDING) {
            payments.rejectPending(companyId, bill.getId(), reason, staffId);
            bill.paymentRejected();
            publish(companyId, bill, BillEvent.Type.PAYMENT_REJECTED);
        }
    }

    private Locked lock(long orderId, int version) {
        Locked locked = lock(orders.findRef(orderId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND)));
        if (locked.order().getVersion() != version) {
            throw new BusinessException(ErrorCode.CONCURRENT_UPDATE);
        }
        return locked;
    }

    private Locked lock(Ref ref) {
        Bill bill = bills.lock(ref.getBillId()).orElseThrow();
        return new Locked(bill, orders.lock(ref.getId()).orElseThrow());
    }

    private static void requireStatus(boolean allowed) {
        if (!allowed) {
            throw new BusinessException(ErrorCode.ORDER_INVALID_STATUS);
        }
    }

    // Flushed first, so the client gets the version it must send next time.
    private AdminOrderDto changed(long companyId, CurrentPrincipal staff, Locked locked) {
        orders.flush();
        publish(companyId, locked.bill(), BillEvent.Type.ORDER_STATUS_CHANGED);
        return admin.toDto(companyId, locked.order(), locked.bill(), staff);
    }

    private void publish(long companyId, Bill bill, BillEvent.Type type) {
        events.publishAfterCommit(companyId, bill.getId(), type);
    }
}
