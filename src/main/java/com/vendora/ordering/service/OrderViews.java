package com.vendora.ordering.service;

import com.vendora.common.i18n.LocalText;
import com.vendora.company.service.OrderingShop;
import com.vendora.loyalty.service.MemberLookup;
import com.vendora.ordering.dto.BillView;
import com.vendora.ordering.dto.OrderItemDto;
import com.vendora.ordering.dto.OrderView;
import com.vendora.ordering.entity.Bill;
import com.vendora.ordering.entity.Order;
import com.vendora.ordering.model.BillPaymentStatus;
import com.vendora.ordering.model.DiscountLine;
import com.vendora.ordering.model.OrderActor;
import com.vendora.ordering.model.OrderStatus;
import com.vendora.ordering.model.PaymentSummary;
import com.vendora.ordering.repository.DiningTableRepository;
import com.vendora.ordering.repository.OrderItemRepository;
import com.vendora.ordering.repository.OrderItemRepository.StoredItem;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

// Builds what a customer may see. Call it inside a transaction.
@Component
class OrderViews {

    private final OrderItemRepository items;
    private final DiningTableRepository tables;
    private final BillPayments payments;
    private final MemberLookup members;

    OrderViews(OrderItemRepository items, DiningTableRepository tables, BillPayments payments, MemberLookup members) {
        this.items = items;
        this.tables = tables;
        this.payments = payments;
        this.members = members;
    }

    // Orders of one bill, in the given order.
    List<OrderView> orders(long companyId, Bill bill, List<Order> orders, OrderActor actor) {
        Map<Long, List<StoredItem>> byOrder =
                items.ofOrders(companyId, orders.stream().map(Order::getId).toList());
        String tableName = tableName(bill.getTableId());
        return orders.stream()
                .map(o -> new OrderView(
                        o.getPublicToken(),
                        o.getChannel().name(),
                        o.getQueueNo(),
                        tableName,
                        o.getRoundNo(),
                        o.getStatus().name(),
                        o.getSubtotalSatang(),
                        o.getNote(),
                        o.getCancelledReason(),
                        o.getPlacedAt(),
                        o.getAcceptedAt(),
                        o.getReadyAt(),
                        o.getFinishedAt(),
                        o.getCancelledAt(),
                        canCancel(bill, o, actor),
                        items(byOrder.getOrDefault(o.getId(), List.of()))))
                .toList();
    }

    // orders: null leaves them out of the response.
    BillView bill(OrderingShop shop, Bill bill, List<OrderView> orders) {
        PaymentSummary latest = payments.latest(shop.companyId(), bill.getId()).orElse(null);
        Integer pointsEarned =
                bill.getPaymentStatus() == BillPaymentStatus.PAID && latest != null && "PAID".equals(latest.status())
                        ? members.pointsEarned(latest.id())
                        : null;
        return new BillView(
                bill.getPublicToken(),
                bill.getBillType().name(),
                tableName(bill.getTableId()),
                bill.getStatus().name(),
                bill.getPaymentStatus().name(),
                bill.getPreferredPaymentMethod(),
                bill.getSubtotalSatang(),
                bill.getDiscountSatang(),
                bill.getTotalSatang(),
                bill.getBillRequestedAt(),
                bill.getOpenedAt(),
                bill.getPaidAt(),
                shop.enabledMethods(),
                shop.slipUploadEnabled(),
                latest,
                orders,
                discounts(bill),
                pointsEarned,
                bill.getSubtotalSatang() > 0 && bill.getTotalSatang() == 0);
    }

    // Design ITER6 §10.1. Phase 2 (I6-D): the promotion names from bill.getPromoSnapshot().
    static List<DiscountLine> discounts(Bill bill) {
        return DiscountLine.of(
                bill.getPromoDiscountSatang(),
                null,
                null,
                bill.getManualDiscountSatang(),
                bill.getPointsRedeemed(),
                bill.getPointsDiscountSatang());
    }

    String tableName(Long tableId) {
        return tableId == null ? null : tables.findName(tableId).orElse(null);
    }

    // BR-QA1; the same conditions OrderStatusService checks under the lock.
    private static boolean canCancel(Bill bill, Order order, OrderActor actor) {
        return order.getStatus() == OrderStatus.PLACED
                && bill.isOpen()
                && bill.getPaymentStatus() != BillPaymentStatus.PAID
                && actor.owns(order.getCustomerId(), order.getGuestId());
    }

    static List<OrderItemDto> items(List<StoredItem> items) {
        return items.stream()
                .map(i -> new OrderItemDto(
                        LocalText.of(i.name(), i.nameEn()),
                        i.quantity(),
                        i.unitPriceSatang(),
                        i.fullUnitPriceSatang(),
                        i.optionsTotalSatang(),
                        i.lineTotalSatang(),
                        i.note(),
                        i.options().stream()
                                .map(o -> new OrderItemDto.Option(
                                        o.groupName(), LocalText.of(o.name(), o.nameEn()), o.priceDeltaSatang()))
                                .toList()))
                .toList();
    }
}
