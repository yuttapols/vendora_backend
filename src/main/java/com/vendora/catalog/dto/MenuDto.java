package com.vendora.catalog.dto;

import java.util.List;

// Public storefront menu (design §2.6). Seen by anyone: never add stock numbers, sku, version or internal ids
// other than the category, product, group and option ids that orders will need (Q4).
public record MenuDto(String locale, List<Category> categories) {

    public record Category(long id, String name, List<Product> products) {}

    // fullPriceSatang: the price before a markdown, left out when there is none. For display only.
    // orderable = available && !soldOut; soldOut = trackStock && stockQty == 0 (BR-S8).
    public record Product(
            long id,
            String name,
            String description,
            long priceSatang,
            Long fullPriceSatang,
            String imageUrl,
            String thumbnailUrl,
            boolean orderable,
            boolean soldOut,
            List<OptionGroup> optionGroups) {}

    public record OptionGroup(long id, String name, int minSelect, int maxSelect, List<Option> options) {}

    // An option that is switched off is still sent so the storefront can grey it out (BR-P4).
    public record Option(long id, String name, long priceDeltaSatang, boolean available) {}
}
