package com.vendora.ordering.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.notification.EmailLinks;
import com.vendora.common.tenant.ShopDirectory;
import com.vendora.company.dto.ReceiptSettingsDto;
import com.vendora.company.service.CompanySettingsService;
import com.vendora.ordering.dto.KitchenTicket;
import com.vendora.ordering.entity.Order;
import com.vendora.ordering.repository.OrderItemRepository;
import com.vendora.ordering.repository.OrderItemRepository.StoredItem;
import com.vendora.ordering.repository.OrderRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// TK1 (design ITER5 §4.2). An order in any status can be printed (BR-R5); a cancelled one carries its status so the
// page marks it. The order is read with a query, which always has the shop in its WHERE: an order of another shop
// is a 404.
@Service
@Transactional(readOnly = true)
public class KitchenTicketService {

    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final OrderViews views;
    private final CompanySettingsService settings;
    private final ShopDirectory shops;
    private final EmailLinks links;

    public KitchenTicketService(
            OrderRepository orders,
            OrderItemRepository items,
            OrderViews views,
            CompanySettingsService settings,
            ShopDirectory shops,
            EmailLinks links) {
        this.orders = orders;
        this.items = items;
        this.views = views;
        this.settings = settings;
        this.shops = shops;
        this.links = links;
    }

    public KitchenTicket ticket(long companyId, long orderId) {
        Order o = orders.findRow(orderId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        ReceiptSettingsDto receipt = settings.receiptSettings(companyId);
        boolean showPrice = Boolean.TRUE.equals(receipt.ticketShowPrice());
        String slug = settings.profile(companyId).slug();
        List<StoredItem> lines = items.ofOrders(companyId, List.of(o.getId())).getOrDefault(o.getId(), List.of());
        return new KitchenTicket(
                o.getId(),
                o.getChannel().name(),
                o.getQueueNo(),
                views.tableName(o.getTableId()),
                o.getRoundNo(),
                o.getStatus().name(),
                o.getPlacedAt(),
                shops.timezone(companyId).getId(),
                o.getNote(),
                showPrice,
                receipt.paperWidth(),
                lines.stream().map(i -> item(i, showPrice)).toList(),
                showPrice ? o.getSubtotalSatang() : null,
                links.order(slug, o.getPublicToken()));
    }

    private static KitchenTicket.Item item(StoredItem i, boolean showPrice) {
        return new KitchenTicket.Item(
                i.name(),
                i.nameEn(),
                i.quantity(),
                i.note(),
                i.options().stream()
                        .map(o -> new KitchenTicket.Option(o.name(), o.nameEn()))
                        .toList(),
                showPrice ? i.lineTotalSatang() : null);
    }
}
