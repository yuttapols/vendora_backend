package com.vendora.ordering.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.response.CursorResponse;
import com.vendora.common.response.TimeCursor;
import com.vendora.common.security.TokenHasher;
import com.vendora.company.service.OrderingShop;
import com.vendora.company.service.ShopOrderingService;
import com.vendora.ordering.dto.BillView;
import com.vendora.ordering.dto.MyOrderDto;
import com.vendora.ordering.dto.OrderTrackingDto;
import com.vendora.ordering.entity.Bill;
import com.vendora.ordering.entity.Order;
import com.vendora.ordering.model.OrderActor;
import com.vendora.ordering.repository.BillRepository;
import com.vendora.ordering.repository.OrderQueries;
import com.vendora.ordering.repository.OrderQueries.MyOrderRow;
import com.vendora.ordering.repository.OrderRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Reads of the storefront. They keep working while the shop is closed or unpublished, not while it is suspended.
@Service
@Transactional(readOnly = true)
public class CustomerOrderService {

    private final ShopOrderingService shops;
    private final OrderRepository orders;
    private final BillRepository bills;
    private final OrderQueries queries;
    private final OrderViews views;

    public CustomerOrderService(
            ShopOrderingService shops,
            OrderRepository orders,
            BillRepository bills,
            OrderQueries queries,
            OrderViews views) {
        this.shops = shops;
        this.orders = orders;
        this.bills = bills;
        this.queries = queries;
        this.views = views;
    }

    public OrderTrackingDto track(long companyId, String orderToken, OrderActor actor) {
        if (!TokenHasher.isPublicToken(orderToken)) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        OrderingShop shop = shops.requireNotSuspended(companyId);
        Order order =
                orders.findByPublicToken(orderToken).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        Bill bill = bills.findById(order.getBillId()).orElseThrow();
        return new OrderTrackingDto(
                views.orders(companyId, bill, List.of(order), actor).getFirst(), views.bill(shop, bill, null));
    }

    public BillView bill(long companyId, String billToken, OrderActor actor) {
        if (!TokenHasher.isPublicToken(billToken)) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        OrderingShop shop = shops.requireNotSuspended(companyId);
        Bill bill = bills.findByPublicToken(billToken).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return views.bill(shop, bill, views.orders(companyId, bill, orders.findByBill(bill.getId()), actor));
    }

    public CursorResponse<MyOrderDto> mine(long companyId, OrderActor actor, String cursor, int size) {
        TimeCursor after = TimeCursor.decode(cursor);
        shops.requireNotSuspended(companyId);
        if (!actor.isCustomer() && actor.guestId() == null) {
            return new CursorResponse<>(List.of(), null);
        }
        CursorResponse<MyOrderRow> page = TimeCursor.page(
                queries.myPage(companyId, actor, after, size),
                size,
                last -> new TimeCursor(last.order().placedAt(), last.id()));
        return new CursorResponse<>(page.items().stream().map(MyOrderRow::order).toList(), page.nextCursor());
    }
}
