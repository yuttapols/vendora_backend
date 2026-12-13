package com.vendora.catalog.service;

import com.vendora.catalog.repository.MenuQueries;
import com.vendora.catalog.repository.MenuQueries.OptionRow;
import com.vendora.catalog.repository.OrderCatalogQueries;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Prices and availability for ordering. Two queries on the database and never the menu cache: a stale price
// would be charged to the customer.
@Service
@Transactional(readOnly = true)
public class OrderCatalog {

    public record Option(long id, String name, String nameEn, long priceDeltaSatang, boolean available) {}

    // Live options only; a group without any is not returned, the same as in the menu.
    public record Group(long id, String name, int minSelect, int maxSelect, List<Option> options) {}

    // listed = visible in the menu. Never show the name of a product that is not listed.
    public record Item(
            long id,
            String name,
            String nameEn,
            long priceSatang,
            Long fullPriceSatang,
            boolean listed,
            boolean available,
            boolean trackStock,
            int stockQty,
            List<Group> groups) {

        public boolean sellable() {
            return listed && available && !(trackStock && stockQty == 0);
        }
    }

    private final OrderCatalogQueries products;
    private final MenuQueries options;

    public OrderCatalog(OrderCatalogQueries products, MenuQueries options) {
        this.products = products;
        this.options = options;
    }

    // Ids that do not exist or belong to another shop are missing from the result.
    public Map<Long, Item> load(long companyId, Collection<Long> productIds) {
        Map<Long, List<Group>> groups = groups(options.options(companyId, productIds));
        Map<Long, Item> items = new LinkedHashMap<>();
        for (OrderCatalogQueries.Row r : products.products(companyId, productIds)) {
            items.put(
                    r.id(),
                    new Item(
                            r.id(),
                            r.name(),
                            r.nameEn(),
                            r.priceSatang(),
                            r.fullPriceSatang(),
                            r.listed(),
                            r.available(),
                            r.trackStock(),
                            r.stockQty(),
                            groups.getOrDefault(r.id(), List.of())));
        }
        return items;
    }

    private static Map<Long, List<Group>> groups(List<OptionRow> rows) {
        Map<Long, List<Group>> byProduct = new LinkedHashMap<>();
        Map<Long, Group> byId = new LinkedHashMap<>();
        for (OptionRow r : rows) {
            byId.computeIfAbsent(r.groupId(), id -> {
                        Group g = new Group(id, r.groupName(), r.minSelect(), r.maxSelect(), new ArrayList<>());
                        byProduct
                                .computeIfAbsent(r.productId(), p -> new ArrayList<>())
                                .add(g);
                        return g;
                    })
                    .options()
                    .add(new Option(
                            r.optionId(), r.optionName(), r.optionNameEn(), r.priceDeltaSatang(), r.available()));
        }
        return byProduct;
    }
}
