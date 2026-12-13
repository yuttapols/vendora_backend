package com.vendora.catalog.service;

import com.vendora.catalog.dto.AvailabilityDto;
import com.vendora.catalog.dto.BulkRequest;
import com.vendora.catalog.dto.BulkResult;
import com.vendora.catalog.dto.ProductDto;
import com.vendora.catalog.dto.ProductFilter;
import com.vendora.catalog.dto.ProductRequest;
import com.vendora.catalog.entity.Product;
import com.vendora.catalog.entity.ProductFields;
import com.vendora.catalog.mapper.ProductMapper;
import com.vendora.catalog.repository.CatalogQueries;
import com.vendora.catalog.repository.CategoryRepository;
import com.vendora.catalog.repository.ProductRepository;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.response.PageResponse;
import com.vendora.image.model.ProductImageUrls;
import com.vendora.image.service.ImageService;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// companyId comes from TenantContext; the JPA repositories are scoped by @TenantId as well.
@Service
@Transactional
public class ProductService {

    private final ProductRepository products;
    private final CategoryRepository categories;
    private final CatalogQueries queries;
    private final OptionGroupService optionGroups;
    private final ProductMapper mapper;
    private final MenuCache menu;
    private final CatalogLimitGuard limits;
    private final ImageService images;
    private final Clock clock;

    public ProductService(
            ProductRepository products,
            CategoryRepository categories,
            CatalogQueries queries,
            OptionGroupService optionGroups,
            ProductMapper mapper,
            MenuCache menu,
            CatalogLimitGuard limits,
            ImageService images,
            Clock clock) {
        this.products = products;
        this.categories = categories;
        this.queries = queries;
        this.optionGroups = optionGroups;
        this.mapper = mapper;
        this.menu = menu;
        this.limits = limits;
        this.images = images;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<ProductDto> list(long companyId, ProductFilter filter, String sort, int page, int size) {
        String orderBy = ProductSort.orderBy(sort);
        List<CatalogQueries.ProductRow> rows = queries.products(companyId, filter, orderBy, size, (long) page * size);
        Map<Long, ProductImageUrls> urls = images.productUrls(
                companyId,
                rows.stream()
                        .map(CatalogQueries.ProductRow::imageId)
                        .filter(Objects::nonNull)
                        .toList());
        List<ProductDto> items = rows.stream()
                .map(r -> {
                    ProductImageUrls u = r.imageId() == null
                            ? ProductImageUrls.NONE
                            : urls.getOrDefault(r.imageId(), ProductImageUrls.NONE);
                    return r.dto().withImage(u.imageUrl(), u.thumbnailUrl());
                })
                .toList();
        return new PageResponse<>(items, page, size, queries.countProducts(companyId, filter));
    }

    @Transactional(readOnly = true)
    public ProductDto get(long companyId, long id) {
        Product product = live(id);
        return mapper.toDto(product, optionGroups.of(companyId, id));
    }

    public ProductDto create(long companyId, ProductRequest req) {
        if (req.optionGroups() != null) {
            OptionGroupService.validate(req.optionGroups(), "optionGroups");
        }
        requireLiveCategory(req.categoryId());
        List<com.vendora.catalog.dto.OptionGroupRequest> groups =
                req.optionGroups() == null ? List.of() : req.optionGroups();
        limits.addProduct(
                companyId,
                groups.size(),
                groups.stream().mapToInt(g -> g.options().size()).sum());
        Product product = products.saveAndFlush(Product.create(fields(req)));
        if (req.optionGroups() != null) {
            optionGroups.createFor(product.getId(), req.optionGroups());
        }
        menu.invalidateAfterCommit(companyId);
        return mapper.toDto(product, optionGroups.of(companyId, product.getId()));
    }

    // The entity is loaded fresh, so it cannot know which version the client edited: compare here.
    public ProductDto update(long companyId, long id, ProductRequest req) {
        if (req.version() == null) {
            throw new InvalidFieldsException(List.of(InvalidField.required("version")));
        }
        Product product = live(id);
        if (product.getVersion() != req.version()) {
            throw new BusinessException(ErrorCode.CONCURRENT_UPDATE);
        }
        if (product.getCategoryId() != req.categoryId()) {
            requireLiveCategory(req.categoryId());
        }
        product.apply(fields(req));
        products.flush();
        menu.invalidateAfterCommit(companyId);
        return mapper.toDto(product, optionGroups.of(companyId, id));
    }

    // A toggle that ends in the same state either way, so no version is needed from the client.
    public AvailabilityDto setAvailability(long companyId, long id, boolean available) {
        Product product = live(id);
        product.setAvailable(available);
        products.flush();
        menu.invalidateAfterCommit(companyId);
        return new AvailabilityDto(product.getId(), product.isAvailable(), product.getVersion());
    }

    // BR-P5: soft delete, so past orders can still point at the row.
    public void delete(long companyId, long id) {
        Product product = live(id);
        product.delete(clock.instant());
        Long image = product.changeImage(null);
        products.flush();
        queries.deleteOptionGroupsOf(companyId, List.of(id), clock.instant());
        if (image != null) {
            images.releaseProductImages(companyId, List.of(image));
        }
        menu.invalidateAfterCommit(companyId);
    }

    // All or nothing: one id that is not a live product of this shop fails the whole request.
    public BulkResult bulk(long companyId, BulkRequest req) {
        if (new HashSet<>(req.ids()).size() != req.ids().size()) {
            throw new InvalidFieldsException(List.of(new InvalidField("ids", "Invalid", "validation.ids.duplicate")));
        }
        boolean move = "MOVE".equals(req.action());
        if (move && req.categoryId() == null) {
            throw new InvalidFieldsException(List.of(InvalidField.required("categoryId")));
        }
        if (move && !queries.liveCategoryExists(companyId, req.categoryId())) {
            throw notFound();
        }
        Set<Long> live = queries.lockLiveProducts(companyId, req.ids());
        if (live.size() != req.ids().size()) {
            throw notFound();
        }
        Instant now = clock.instant();
        int affected = switch (req.action()) {
            case "ACTIVATE" -> queries.setAvailable(companyId, live, true, now);
            case "DEACTIVATE" -> queries.setAvailable(companyId, live, false, now);
            case "DELETE" -> {
                List<Long> released = queries.imageIds(companyId, live);
                int deleted = queries.deleteProducts(companyId, live, now);
                queries.deleteOptionGroupsOf(companyId, live, now);
                images.releaseProductImages(companyId, released);
                yield deleted;
            }
            case "MOVE" -> queries.moveProducts(companyId, live, req.categoryId(), now);
            default -> throw new IllegalArgumentException("Unknown bulk action " + req.action());
        };
        menu.invalidateAfterCommit(companyId);
        return new BulkResult(affected);
    }

    private void requireLiveCategory(long categoryId) {
        categories.findLive(categoryId).orElseThrow(ProductService::notFound);
    }

    private Product live(long id) {
        return products.findLive(id).orElseThrow(ProductService::notFound);
    }

    private static ProductFields fields(ProductRequest req) {
        if (req.fullPriceSatang() != null && req.fullPriceSatang() <= req.priceSatang()) {
            throw new InvalidFieldsException(
                    List.of(new InvalidField("fullPriceSatang", "FullPrice", "validation.product.fullPrice")));
        }
        return new ProductFields(
                req.categoryId(),
                req.name(),
                req.nameEn(),
                req.description(),
                req.descriptionEn(),
                req.sku(),
                req.priceSatang(),
                req.fullPriceSatang(),
                req.available() == null || req.available(),
                req.trackStock() != null && req.trackStock(),
                req.lowStockThreshold() == null ? 5 : req.lowStockThreshold(),
                req.sortOrder() == null ? 0 : req.sortOrder());
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }
}
