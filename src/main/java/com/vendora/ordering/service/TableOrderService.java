package com.vendora.ordering.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.i18n.SupportedLocales;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimitService;
import com.vendora.common.realtime.BillEvent;
import com.vendora.common.realtime.BillEvents;
import com.vendora.common.security.TokenHasher;
import com.vendora.company.service.Capability;
import com.vendora.company.service.OrderingShop;
import com.vendora.company.service.ShopOrderingService;
import com.vendora.ordering.OrderLimits;
import com.vendora.ordering.dto.BillView;
import com.vendora.ordering.dto.TableOrderRequest;
import com.vendora.ordering.dto.TableOrderResponse;
import com.vendora.ordering.dto.TableView;
import com.vendora.ordering.entity.Bill;
import com.vendora.ordering.entity.DiningTable;
import com.vendora.ordering.entity.Order;
import com.vendora.ordering.model.BillPaymentStatus;
import com.vendora.ordering.model.OrderActor;
import com.vendora.ordering.model.PricedOrder;
import com.vendora.ordering.repository.BillRepository;
import com.vendora.ordering.repository.DiningTableRepository;
import com.vendora.ordering.repository.OrderItemRepository;
import com.vendora.ordering.repository.OrderRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Type B: everyone who scanned the QR adds rounds to the one open bill of the table. The steps follow design ITER3
// §4.1 and their order is the lock order of the whole system: key, table, bill, order.
@Service
@Transactional
public class TableOrderService {

    private static final Logger log = LoggerFactory.getLogger(TableOrderService.class);

    // created = false: the same request was sent before and this is the order it made.
    public record Result(boolean created, TableOrderResponse order) {}

    private final ShopOrderingService shops;
    private final OrderIdempotency idempotency;
    private final OrderPricing pricing;
    private final RateLimitService rateLimits;
    private final DiningTableRepository tables;
    private final BillRepository bills;
    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final BillAccess billAccess;
    private final BillDiscounts discounts;
    private final BillEvents events;
    private final Clock clock;

    public TableOrderService(
            ShopOrderingService shops,
            OrderIdempotency idempotency,
            OrderPricing pricing,
            RateLimitService rateLimits,
            DiningTableRepository tables,
            BillRepository bills,
            OrderRepository orders,
            OrderItemRepository items,
            BillAccess billAccess,
            BillDiscounts discounts,
            BillEvents events,
            Clock clock) {
        this.shops = shops;
        this.idempotency = idempotency;
        this.pricing = pricing;
        this.rateLimits = rateLimits;
        this.tables = tables;
        this.bills = bills;
        this.orders = orders;
        this.items = items;
        this.billAccess = billAccess;
        this.discounts = discounts;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public TableView table(long companyId, String qrToken) {
        requireFormat(qrToken);
        OrderingShop shop = shops.require(companyId, Capability.TABLE_ORDERING, false);
        DiningTable table = tables.findLiveByQrToken(qrToken).orElseThrow(TableOrderService::tableNotFound);
        TableView.OpenBill open = bills.findOpenOfTable(table.getId())
                .map(b -> new TableView.OpenBill(
                        b.getPublicToken(),
                        b.getTotalSatang(),
                        orders.countOfBill(b.getId()),
                        b.getBillRequestedAt(),
                        b.getPaymentStatus().name()))
                .orElse(null);
        return new TableView(
                table.getName(), table.isOrderingEnabled(), open == null && shop.tableOrderRequiresOpenBill(), open);
    }

    public Result place(long companyId, String qrToken, OrderActor actor, UUID idempotencyKey, TableOrderRequest req) {
        requireFormat(qrToken);
        Order.Idempotency request = idempotency.of(idempotencyKey, "TABLE:" + qrToken, req);
        Order earlier = idempotency.findEarlier(companyId, request).orElse(null);
        if (earlier != null) {
            return new Result(
                    false, response(earlier, bills.findById(earlier.getBillId()).orElseThrow()));
        }
        rateLimits.consume(RateLimitRule.ORDER_ACTOR_MINUTE, actor.rateLimitKey(companyId));
        rateLimits.consume(RateLimitRule.ORDER_ACTOR_HOUR, actor.rateLimitKey(companyId));
        OrderingShop shop = shops.require(companyId, Capability.TABLE_ORDERING, true);
        consumePerTable(RateLimitRule.ORDER_TABLE, companyId, qrToken);

        Instant now = now();
        DiningTable table = tables.lockLiveByQrToken(qrToken).orElseThrow(TableOrderService::tableNotFound);
        if (!table.isOrderingEnabled()) {
            throw new BusinessException(ErrorCode.TABLE_ORDERING_DISABLED);
        }
        Bill bill = bills.lockOpenOfTable(table.getId()).orElseGet(() -> open(shop, table, now));
        // BR-TB1: the total must not change while a payment of it is waiting.
        if (bill.getPaymentStatus() != BillPaymentStatus.UNPAID) {
            throw new BusinessException(ErrorCode.BILL_PAYMENT_IN_PROGRESS);
        }
        // Safe without a retry: the bill is locked, so no other round can take this number.
        int round = orders.lastRound(bill.getId()) + 1;
        PricedOrder priced = pricing.price(companyId, req.items());
        OrderLimits.checkBill(
                round,
                items.countOfBill(companyId, bill.getId()) + priced.lines().size(),
                bill.getSubtotalSatang() + priced.subtotalSatang());
        Order order = orders.save(Order.forTable(
                bill,
                TokenHasher.newPublicToken(),
                round,
                now.atZone(shop.zone()).toLocalDate(),
                actor,
                SupportedLocales.normalize(LocaleContextHolder.getLocale()).getLanguage(),
                req.note(),
                priced.subtotalSatang(),
                now,
                request));
        items.insert(companyId, order.getId(), priced);
        bill.claim(actor);
        bill.changeSubtotal(orders.sumOfBill(bill.getId()));
        discounts.refresh(companyId, bill, now, BillDiscounts.Cause.ROUND_ADDED);
        events.publishAfterCommit(companyId, bill.getId(), BillEvent.Type.ORDER_PLACED);
        log.info("Order {} placed with {} lines", order.getId(), priced.lines().size());
        return new Result(true, response(order, bill));
    }

    // BR-TB5. Pressing again is fine: staff keep seeing how long the table has really waited. A bill whose total is
    // 0 (points or discounts cover it) closes here with a payment NONE (design ITER6 §4.4).
    public BillView requestBill(long companyId, String qrToken, OrderActor actor, String paymentMethod) {
        requireFormat(qrToken);
        OrderingShop shop = shops.require(companyId, Capability.TABLE_ORDERING, false);
        consumePerTable(RateLimitRule.REQUEST_BILL, companyId, qrToken);
        if (paymentMethod != null && !shop.enabledMethods().contains(paymentMethod)) {
            throw new BusinessException(ErrorCode.PAYMENT_METHOD_DISABLED);
        }
        DiningTable table = tables.lockLiveByQrToken(qrToken).orElseThrow(TableOrderService::tableNotFound);
        Bill bill =
                bills.lockOpenOfTable(table.getId()).orElseThrow(() -> new BusinessException(ErrorCode.BILL_NOT_OPEN));
        if (bill.getSubtotalSatang() == 0) {
            throw new BusinessException(ErrorCode.NOTHING_TO_PAY);
        }
        Instant now = now();
        bill.requestBill(paymentMethod, now);
        events.publishAfterCommit(companyId, bill.getId(), BillEvent.Type.BILL_REQUESTED);
        discounts.refresh(companyId, bill, now, BillDiscounts.Cause.BILL_REQUESTED);
        return billAccess.view(companyId, bill.getId(), actor);
    }

    private Bill open(OrderingShop shop, DiningTable table, Instant now) {
        if (shop.tableOrderRequiresOpenBill()) {
            throw new BusinessException(ErrorCode.TABLE_NOT_OPEN);
        }
        return bills.save(Bill.forTable(TokenHasher.newPublicToken(), table.getId(), null, now));
    }

    // Keyed by id, not by token, so a new QR code does not reset the count. Reads the id only: loading the table
    // here would keep its old state after the lock.
    private void consumePerTable(RateLimitRule rule, long companyId, String qrToken) {
        long tableId = tables.findLiveIdByQrToken(qrToken).orElseThrow(TableOrderService::tableNotFound);
        rateLimits.consume(rule, companyId + ":" + tableId);
    }

    // Microseconds, as Postgres keeps them: the first response shows the same time as every later one.
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static void requireFormat(String qrToken) {
        if (!TokenHasher.isOpaqueToken(qrToken)) {
            throw tableNotFound();
        }
    }

    private static BusinessException tableNotFound() {
        return new BusinessException(ErrorCode.TABLE_NOT_FOUND);
    }

    private static TableOrderResponse response(Order order, Bill bill) {
        return new TableOrderResponse(
                order.getPublicToken(),
                bill.getPublicToken(),
                order.getRoundNo(),
                order.getSubtotalSatang(),
                bill.getTotalSatang());
    }
}
