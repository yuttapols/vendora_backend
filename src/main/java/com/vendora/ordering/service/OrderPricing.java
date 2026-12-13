package com.vendora.ordering.service;

import com.vendora.catalog.service.OrderCatalog;
import com.vendora.catalog.service.OrderCatalog.Group;
import com.vendora.catalog.service.OrderCatalog.Item;
import com.vendora.catalog.service.OrderCatalog.Option;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.i18n.LocalText;
import com.vendora.ordering.OrderLimits;
import com.vendora.ordering.dto.OrderItemRequest;
import com.vendora.ordering.model.PricedOrder;
import com.vendora.ordering.model.PricedOrder.Choice;
import com.vendora.ordering.model.PricedOrder.Line;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

// Rules of design ITER3 §4.2 (BR-O2, BR-O3, BR-S2). Every amount is computed here from database prices.
@Service
public class OrderPricing {

    private final OrderCatalog catalog;

    public OrderPricing(OrderCatalog catalog) {
        this.catalog = catalog;
    }

    // Checks stock but does not take it; stock is deducted when staff accept the order (BR-S3).
    public PricedOrder price(long companyId, List<OrderItemRequest> items) {
        if (items.size() > OrderLimits.MAX_ITEMS_PER_ORDER) {
            throw new BusinessException(ErrorCode.ORDER_TOO_MANY_ITEMS);
        }
        // Several lines of one product count together. Sorted, so errors list ids in a stable order.
        Map<Long, Integer> wanted = items.stream()
                .collect(Collectors.toMap(
                        OrderItemRequest::productId, OrderItemRequest::quantity, Integer::sum, TreeMap::new));
        Map<Long, Item> products = catalog.load(companyId, wanted.keySet());
        requireSellable(wanted.keySet(), products);
        List<Line> lines = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            lines.add(line(i, items.get(i), products.get(items.get(i).productId())));
        }
        requireStock(wanted, products);
        return new PricedOrder(
                List.copyOf(lines),
                lines.stream().mapToLong(Line::lineTotalSatang).sum());
    }

    // One answer for missing, deleted, hidden, sold out and other shops' products. A name is shown only when the
    // customer can see it in the menu, so ids cannot be used to read hidden products.
    private static void requireSellable(Set<Long> ids, Map<Long, Item> products) {
        List<Long> refused = ids.stream()
                .filter(id -> products.get(id) == null || !products.get(id).sellable())
                .toList();
        if (!refused.isEmpty()) {
            String names = refused.stream()
                    .map(id -> {
                        Item p = products.get(id);
                        return p != null && p.listed() ? LocalText.of(p.name(), p.nameEn()) : "#" + id;
                    })
                    .collect(Collectors.joining(", "));
            throw new BusinessException(ErrorCode.PRODUCT_UNAVAILABLE, Map.of("productIds", refused), names);
        }
    }

    private static Line line(int index, OrderItemRequest item, Item product) {
        Set<Long> selected = new HashSet<>(item.optionIds());
        List<Choice> choices = new ArrayList<>(selected.size());
        boolean valid = selected.size() == item.optionIds().size();
        for (Group group : product.groups()) {
            int count = 0;
            for (Option option : group.options()) {
                if (selected.contains(option.id())) {
                    count++;
                    valid &= option.available();
                    choices.add(new Choice(
                            option.id(), group.name(), option.name(), option.nameEn(), option.priceDeltaSatang()));
                }
            }
            valid &= count >= group.minSelect() && count <= group.maxSelect();
        }
        // Anything left over is an option of another product, or a deleted one.
        if (!valid || choices.size() != selected.size()) {
            throw new BusinessException(
                    ErrorCode.INVALID_OPTION_SELECTION,
                    Map.of("itemIndex", index, "productId", product.id()),
                    LocalText.of(product.name(), product.nameEn()));
        }
        long optionsTotal = choices.stream().mapToLong(Choice::priceDeltaSatang).sum();
        return new Line(
                product.id(),
                product.name(),
                product.nameEn(),
                product.priceSatang(),
                product.fullPriceSatang(),
                optionsTotal,
                item.quantity(),
                (product.priceSatang() + optionsTotal) * item.quantity(),
                item.note(),
                List.copyOf(choices));
    }

    // Says which products, never how many are left (design ITER3 Q7).
    private static void requireStock(Map<Long, Integer> wanted, Map<Long, Item> products) {
        List<Long> insufficient = wanted.entrySet().stream()
                .filter(e -> products.get(e.getKey()).trackStock()
                        && products.get(e.getKey()).stockQty() < e.getValue())
                .map(Map.Entry::getKey)
                .toList();
        if (!insufficient.isEmpty()) {
            throw new BusinessException(ErrorCode.INSUFFICIENT_STOCK, Map.of("productIds", insufficient));
        }
    }
}
