package com.vendora.ordering.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.response.CursorResponse;
import com.vendora.common.response.TimeCursor;
import com.vendora.common.search.HistoryQuery;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.Masking;
import com.vendora.common.tenant.ShopDirectory;
import com.vendora.ordering.dto.AdminOrderDto;
import com.vendora.ordering.dto.AdminOrderRow;
import com.vendora.ordering.dto.OrderItemDto;
import com.vendora.ordering.entity.Bill;
import com.vendora.ordering.entity.Order;
import com.vendora.ordering.model.AdminOrderFilter;
import com.vendora.ordering.repository.BillRepository;
import com.vendora.ordering.repository.OrderItemRepository;
import com.vendora.ordering.repository.OrderQueries;
import com.vendora.ordering.repository.OrderRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Reads of the back office.
@Service
@Transactional(readOnly = true)
public class AdminOrderService {

    private static final String ADMIN = "ADMIN_COMPANY";

    private final OrderRepository orders;
    private final BillRepository bills;
    private final OrderItemRepository items;
    private final OrderQueries queries;
    private final OrderViews views;
    private final ShopDirectory shops;
    private final Clock clock;

    public AdminOrderService(
            OrderRepository orders,
            BillRepository bills,
            OrderItemRepository items,
            OrderQueries queries,
            OrderViews views,
            ShopDirectory shops,
            Clock clock) {
        this.orders = orders;
        this.bills = bills;
        this.items = items;
        this.queries = queries;
        this.views = views;
        this.shops = shops;
        this.clock = clock;
    }

    // Without from, to and q this is the order board's request and works as before (design ITER4 §7).
    public CursorResponse<AdminOrderRow> list(
            long companyId,
            List<String> statuses,
            String channel,
            List<String> paymentStatuses,
            LocalDate from,
            LocalDate to,
            String q,
            String cursor,
            int size,
            CurrentPrincipal staff) {
        TimeCursor after = TimeCursor.decode(cursor);
        HistoryQuery.Search search = HistoryQuery.search(q, ADMIN.equals(staff.role()));
        HistoryQuery.Range range = from == null && to == null && search == null
                ? null
                : HistoryQuery.range(from, to, search != null, shops.timezone(companyId), clock);
        List<AdminOrderRow> rows = queries.adminPage(
                companyId, new AdminOrderFilter(statuses, channel, paymentStatuses, range, search), after, size);
        // Two queries for the dishes of the whole page.
        var lines =
                items.ofOrders(companyId, rows.stream().map(AdminOrderRow::id).toList());
        return TimeCursor.page(
                rows.stream()
                        .map(r -> r.withItems(OrderViews.items(lines.getOrDefault(r.id(), List.of()))))
                        .toList(),
                size,
                last -> new TimeCursor(last.placedAt(), last.id()));
    }

    public AdminOrderDto detail(long companyId, long orderId, CurrentPrincipal staff) {
        Order order = orders.findById(orderId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return toDto(companyId, order, bills.findById(order.getBillId()).orElseThrow(), staff);
    }

    // Public so the transactional proxy passes it to the real object.
    public AdminOrderDto toDto(long companyId, Order o, Bill bill, CurrentPrincipal staff) {
        List<OrderItemDto> lines =
                OrderViews.items(items.ofOrders(companyId, List.of(o.getId())).getOrDefault(o.getId(), List.of()));
        boolean full = ADMIN.equals(staff.role());
        return new AdminOrderDto(
                o.getId(),
                o.getVersion(),
                o.getBillId(),
                o.getChannel().name(),
                o.getQueueNo(),
                views.tableName(o.getTableId()),
                o.getRoundNo(),
                o.getStatus().name(),
                o.getGuestName(),
                o.getSubtotalSatang(),
                lines.stream().mapToInt(OrderItemDto::quantity).sum(),
                bill.getPaymentStatus().name(),
                bill.getPreferredPaymentMethod(),
                o.getPlacedAt(),
                full || o.getGuestPhone() == null ? o.getGuestPhone() : Masking.phone(o.getGuestPhone()),
                full || o.getGuestEmail() == null ? o.getGuestEmail() : Masking.email(o.getGuestEmail()),
                o.getNote(),
                o.getCancelledReason(),
                o.getAcceptedAt(),
                o.getReadyAt(),
                o.getFinishedAt(),
                o.getCancelledAt(),
                o.getPublicToken(),
                lines);
    }
}
