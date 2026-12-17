package com.vendora.ordering.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.i18n.SupportedLocales;
import com.vendora.common.numbering.CounterService;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimitService;
import com.vendora.common.realtime.BillEvent;
import com.vendora.common.realtime.BillEvents;
import com.vendora.common.security.TokenHasher;
import com.vendora.company.service.Capability;
import com.vendora.company.service.OrderingShop;
import com.vendora.company.service.ShopOrderingService;
import com.vendora.loyalty.model.Member;
import com.vendora.loyalty.service.MemberLookup;
import com.vendora.loyalty.service.PointsLedger;
import com.vendora.ordering.OrderLimits;
import com.vendora.ordering.dto.QueueOrderRequest;
import com.vendora.ordering.dto.QueueOrderResponse;
import com.vendora.ordering.entity.Bill;
import com.vendora.ordering.entity.Order;
import com.vendora.ordering.model.OrderActor;
import com.vendora.ordering.model.PricedOrder;
import com.vendora.ordering.repository.BillRepository;
import com.vendora.ordering.repository.OrderItemRepository;
import com.vendora.ordering.repository.OrderRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Type A: one order, one bill, one queue number, in one transaction. The steps follow design ITER3 §4.1 and ITER6
// §4.3: price, insert the bill, redeem points (the member's row), the queue counter, insert the order. Their order is
// the lock order of the whole system, so do not move them: the shop's queue counter row is never held while waiting
// for a member's row.
@Service
public class QueueOrderService {

    private static final Logger log = LoggerFactory.getLogger(QueueOrderService.class);
    private static final int MAX_GUEST_NAME = 40;

    // created = false: the same request was sent before and this is the order it made.
    public record Result(boolean created, QueueOrderResponse order) {}

    private final ShopOrderingService shops;
    private final OrderIdempotency idempotency;
    private final OrderPricing pricing;
    private final CounterService counters;
    private final RateLimitService rateLimits;
    private final BillRepository bills;
    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final MemberLookup members;
    private final BillDiscounts discounts;
    private final BillPoints points;
    private final OrderEmail email;
    private final BillEvents events;
    private final Clock clock;

    public QueueOrderService(
            ShopOrderingService shops,
            OrderIdempotency idempotency,
            OrderPricing pricing,
            CounterService counters,
            RateLimitService rateLimits,
            BillRepository bills,
            OrderRepository orders,
            OrderItemRepository items,
            MemberLookup members,
            BillDiscounts discounts,
            BillPoints points,
            OrderEmail email,
            BillEvents events,
            Clock clock) {
        this.shops = shops;
        this.idempotency = idempotency;
        this.pricing = pricing;
        this.counters = counters;
        this.rateLimits = rateLimits;
        this.bills = bills;
        this.orders = orders;
        this.items = items;
        this.members = members;
        this.discounts = discounts;
        this.points = points;
        this.email = email;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public Result place(long companyId, OrderActor actor, UUID idempotencyKey, QueueOrderRequest req) {
        int pointsToRedeem = req.pointsToRedeem();
        // Design ITER6 §5.2, G0 rule 3: only a member who is signed in redeems.
        if (pointsToRedeem > 0 && !actor.isCustomer()) {
            throw new BusinessException(ErrorCode.MEMBER_LOGIN_REQUIRED);
        }
        if (!actor.isCustomer() && req.guestName() == null) {
            throw new InvalidFieldsException(List.of(InvalidField.required("guestName")));
        }
        Order.Idempotency request = idempotency.of(idempotencyKey, "QUEUE", req);
        Order earlier = idempotency.findEarlier(companyId, request).orElse(null);
        if (earlier != null) {
            return new Result(
                    false, response(earlier, bills.findById(earlier.getBillId()).orElseThrow()));
        }
        rateLimits.consume(RateLimitRule.ORDER_ACTOR_MINUTE, actor.rateLimitKey(companyId));
        rateLimits.consume(RateLimitRule.ORDER_ACTOR_HOUR, actor.rateLimitKey(companyId));
        if (pointsToRedeem > 0) {
            rateLimits.consume(RateLimitRule.POINTS_REDEEM, companyId + ":" + actor.customerId());
        }

        OrderingShop shop = shops.require(companyId, Capability.QUEUE_ORDERING, true);
        if (!shop.enabledMethods().contains(req.paymentMethod())) {
            throw new BusinessException(ErrorCode.PAYMENT_METHOD_DISABLED);
        }
        PricedOrder priced = pricing.price(companyId, req.items());
        OrderLimits.checkBill(1, priced.lines().size(), priced.subtotalSatang());
        Order.Contact contact = new Order.Contact(guestName(companyId, actor, req), req.guestPhone(), req.guestEmail());

        // Postgres keeps microseconds. The day of the queue number comes from the same instant as placed_at.
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        LocalDate day = now.atZone(shop.zone()).toLocalDate();
        Bill bill = bills.save(
                Bill.forQueue(TokenHasher.newPublicToken(), actor, req.paymentMethod(), priced.subtotalSatang(), now));
        // Design ITER6 §5.2: fails the whole order (rolled back, no bill left) when the points cannot be redeemed.
        PointsLedger.Taken taken =
                pointsToRedeem > 0 ? points.takeAtCheckout(companyId, bill, actor.customerId(), pointsToRedeem) : null;
        int number = counters.next(companyId, CounterService.Scope.QUEUE, day.toString());
        Order order = orders.save(Order.forQueue(
                bill.getId(),
                TokenHasher.newPublicToken(),
                shop.queuePrefix() + "%03d".formatted(number),
                day,
                actor,
                contact,
                SupportedLocales.normalize(LocaleContextHolder.getLocale()).getLanguage(),
                req.note(),
                priced.subtotalSatang(),
                now,
                request));
        items.insert(companyId, order.getId(), priced);
        if (taken != null) {
            points.recordAtCheckout(taken, bill, order.getQueueNo());
        }
        // The first discount of the bill, and a bill of 0 closes itself now that its order and items exist (design
        // ITER6 §4.4).
        discounts.refresh(companyId, bill, now, BillDiscounts.Cause.ROUND_ADDED);
        email.enqueue(shop, order, priced);
        events.publishAfterCommit(companyId, bill.getId(), BillEvent.Type.ORDER_PLACED);
        log.info("Order {} placed with {} lines", order.getId(), priced.lines().size());
        return new Result(true, response(order, bill));
    }

    private static QueueOrderResponse response(Order order, Bill bill) {
        return new QueueOrderResponse(
                order.getPublicToken(),
                bill.getPublicToken(),
                order.getQueueNo(),
                bill.getTotalSatang(),
                bill.getPreferredPaymentMethod());
    }

    private String guestName(long companyId, OrderActor actor, QueueOrderRequest req) {
        if (req.guestName() != null) {
            return req.guestName();
        }
        String name = members.member(companyId, actor.customerId())
                .map(Member::displayName)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        // A member's name may be longer than the column.
        return name.codePointCount(0, name.length()) <= MAX_GUEST_NAME
                ? name
                : name.substring(0, name.offsetByCodePoints(0, MAX_GUEST_NAME));
    }
}
