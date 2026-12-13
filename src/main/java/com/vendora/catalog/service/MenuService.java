package com.vendora.catalog.service;

import com.vendora.catalog.dto.MenuDto;
import com.vendora.catalog.repository.MenuQueries;
import com.vendora.catalog.repository.MenuQueries.OptionRow;
import com.vendora.catalog.repository.MenuQueries.ProductRow;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.tenant.CompanyStatus;
import com.vendora.common.tenant.CompanyStatusCache;
import com.vendora.common.tenant.ShopDirectory;
import com.vendora.common.tenant.ShopDirectory.ShopVisibility;
import com.vendora.image.model.ProductImageUrls;
import com.vendora.image.service.ImageService;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;

// Storefront menu (design §2.6, §5). companyId comes from the slug that TenantFilter resolved, never from input.
// A cache miss runs at most 4 queries: shop visibility, categories + products, groups + options, images.
@Service
public class MenuService {

    private final MenuCache cache;
    private final MenuQueries queries;
    private final ShopDirectory shops;
    private final CompanyStatusCache companyStatus;
    private final ImageService images;

    public MenuService(
            MenuCache cache,
            MenuQueries queries,
            ShopDirectory shops,
            CompanyStatusCache companyStatus,
            ImageService images) {
        this.cache = cache;
        this.queries = queries;
        this.shops = shops;
        this.companyStatus = companyStatus;
        this.images = images;
    }

    // locale: the ?locale= value; languages: Accept-Language, or null when the header was not sent.
    public MenuDto menu(long companyId, String locale, Enumeration<Locale> languages) {
        // Checked on every request, cache hit or not, so a suspension shows within the status cache TTL (Q1).
        CompanyStatus status = companyStatus.status(companyId);
        if (status == CompanyStatus.SUSPENDED) {
            throw new BusinessException(ErrorCode.COMPANY_SUSPENDED);
        }
        if (status == CompanyStatus.PENDING_VERIFICATION) {
            throw new BusinessException(ErrorCode.SHOP_NOT_PUBLISHED);
        }
        if ("th".equals(locale) || "en".equals(locale)) {
            return cache.get(companyId, locale, () -> build(companyId, locale, null));
        }
        String fromHeader = fromHeader(languages);
        if (fromHeader != null) {
            return cache.get(companyId, fromHeader, () -> build(companyId, fromHeader, null));
        }
        // Neither: the shop's own language. The row read for it is reused on a miss, so still 4 queries.
        ShopVisibility shop = shops.visibility(companyId);
        String own = "en".equals(shop.defaultLocale()) ? "en" : "th";
        return cache.get(companyId, own, () -> build(companyId, own, shop));
    }

    // Reads the database only. Public for the cache race test.
    public MenuDto build(long companyId, String locale) {
        return build(companyId, locale, null);
    }

    private MenuDto build(long companyId, String locale, ShopVisibility known) {
        requireVisible(known != null ? known : shops.visibility(companyId));
        boolean en = "en".equals(locale);
        List<ProductRow> rows = queries.products(companyId);
        if (rows.isEmpty()) {
            return new MenuDto(locale, List.of());
        }
        Map<Long, List<MenuDto.OptionGroup>> groups = groups(
                queries.options(companyId, rows.stream().map(ProductRow::id).toList()), en);
        Map<Long, ProductImageUrls> urls = images.productUrls(
                companyId,
                rows.stream().map(ProductRow::imageId).filter(Objects::nonNull).toList());

        Map<Long, MenuDto.Category> categories = new LinkedHashMap<>();
        for (ProductRow r : rows) {
            MenuDto.Category category = categories.computeIfAbsent(
                    r.categoryId(),
                    id -> new MenuDto.Category(id, text(en, r.categoryName(), r.categoryNameEn()), new ArrayList<>()));
            ProductImageUrls image =
                    r.imageId() == null ? ProductImageUrls.NONE : urls.getOrDefault(r.imageId(), ProductImageUrls.NONE);
            boolean soldOut = r.trackStock() && r.stockQty() == 0;
            List<MenuDto.OptionGroup> productGroups = groups.get(r.id());
            category.products()
                    .add(new MenuDto.Product(
                            r.id(),
                            text(en, r.name(), r.nameEn()),
                            text(en, r.description(), r.descriptionEn()),
                            r.priceSatang(),
                            r.fullPriceSatang(),
                            image.imageUrl(),
                            image.thumbnailUrl(),
                            r.available() && !soldOut,
                            soldOut,
                            productGroups));
        }
        return new MenuDto(locale, List.copyOf(categories.values()));
    }

    // Same order as PublicShopService: hidden first (404), then suspended (403).
    private static void requireVisible(ShopVisibility shop) {
        if (!shop.published() || shop.status() == CompanyStatus.PENDING_VERIFICATION) {
            throw new BusinessException(ErrorCode.SHOP_NOT_PUBLISHED);
        }
        if (shop.status() == CompanyStatus.SUSPENDED) {
            throw new BusinessException(ErrorCode.COMPANY_SUSPENDED);
        }
    }

    // design §2.6: ?locale= th|en wins, then the first th/en in Accept-Language, then the shop's default.
    private static String fromHeader(Enumeration<Locale> languages) {
        if (languages != null) {
            while (languages.hasMoreElements()) {
                String language = languages.nextElement().getLanguage();
                if ("th".equals(language) || "en".equals(language)) {
                    return language;
                }
            }
        }
        return null;
    }

    private static Map<Long, List<MenuDto.OptionGroup>> groups(List<OptionRow> rows, boolean en) {
        Map<Long, List<MenuDto.OptionGroup>> byProduct = new LinkedHashMap<>();
        Map<Long, MenuDto.OptionGroup> byId = new LinkedHashMap<>();
        for (OptionRow r : rows) {
            MenuDto.OptionGroup group = byId.computeIfAbsent(r.groupId(), id -> {
                MenuDto.OptionGroup g = new MenuDto.OptionGroup(
                        id, text(en, r.groupName(), r.groupNameEn()), r.minSelect(), r.maxSelect(), new ArrayList<>());
                byProduct.computeIfAbsent(r.productId(), p -> new ArrayList<>()).add(g);
                return g;
            });
            group.options()
                    .add(new MenuDto.Option(
                            r.optionId(),
                            text(en, r.optionName(), r.optionNameEn()),
                            r.priceDeltaSatang(),
                            r.available()));
        }
        return byProduct;
    }

    // BR-P1: English falls back to Thai when the English text is empty.
    private static String text(boolean en, String th, String english) {
        return en && english != null && !english.isBlank() ? english : th;
    }
}
