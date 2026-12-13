package com.vendora.catalog.service;

import com.vendora.catalog.dto.OptionDto;
import com.vendora.catalog.dto.OptionGroupDto;
import com.vendora.catalog.dto.OptionGroupRequest;
import com.vendora.catalog.dto.OptionRequest;
import com.vendora.catalog.dto.ProductDto;
import com.vendora.catalog.entity.OptionGroup;
import com.vendora.catalog.entity.Product;
import com.vendora.catalog.entity.ProductOption;
import com.vendora.catalog.mapper.ProductMapper;
import com.vendora.catalog.repository.OptionGroupRepository;
import com.vendora.catalog.repository.ProductOptionRepository;
import com.vendora.catalog.repository.ProductRepository;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Option groups of one product, replaced as a whole set (design §2.3). Repositories are scoped by @TenantId.
@Service
@Transactional
public class OptionGroupService {

    private final ProductRepository products;
    private final OptionGroupRepository groups;
    private final ProductOptionRepository options;
    private final ProductMapper mapper;
    private final MenuCache menu;
    private final CatalogLimitGuard limits;
    private final EntityManager em;
    private final Clock clock;

    public OptionGroupService(
            ProductRepository products,
            OptionGroupRepository groups,
            ProductOptionRepository options,
            ProductMapper mapper,
            MenuCache menu,
            CatalogLimitGuard limits,
            EntityManager em,
            Clock clock) {
        this.products = products;
        this.groups = groups;
        this.options = options;
        this.mapper = mapper;
        this.menu = menu;
        this.limits = limits;
        this.em = em;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<OptionGroupDto> of(long companyId, long productId) {
        List<OptionGroup> live = groups.findLiveByProduct(productId);
        if (live.isEmpty()) {
            return List.of();
        }
        Map<Long, List<OptionDto>> byGroup =
                options.findLiveByGroups(live.stream().map(OptionGroup::getId).toList()).stream()
                        .collect(Collectors.groupingBy(
                                ProductOption::getOptionGroupId,
                                LinkedHashMap::new,
                                Collectors.mapping(OptionGroupService::toDto, Collectors.toList())));
        return live.stream()
                .map(g -> new OptionGroupDto(
                        g.getId(),
                        g.getName(),
                        g.getNameEn(),
                        g.getMinSelect(),
                        g.getMaxSelect(),
                        byGroup.getOrDefault(g.getId(), List.of())))
                .toList();
    }

    // PUT /products/{id}/option-groups. The product version goes up so two admins cannot overwrite each other.
    public ProductDto replace(long companyId, long productId, int version, List<OptionGroupRequest> requested) {
        validate(requested, "groups");
        Product product = products.findLive(productId).orElseThrow(OptionGroupService::notFound);
        if (product.getVersion() != version) {
            throw new BusinessException(ErrorCode.CONCURRENT_UPDATE);
        }
        // Locks the product row and bumps its version now (checked against the version we read), so a second
        // admin waits here and then fails the version check above or the version update.
        em.lock(product, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        apply(companyId, productId, requested);
        products.flush();
        menu.invalidateAfterCommit(companyId);
        return mapper.toDto(product, of(companyId, productId));
    }

    // Groups sent with POST /products. The product was just created, so nothing exists to update.
    // The caller (ProductService.create) has already checked the shop limits for these groups.
    void createFor(long productId, List<OptionGroupRequest> requested) {
        apply(null, productId, requested);
        groups.flush();
    }

    // Field rules that span several fields (BR-P3, Q12) and ids sent twice. Run before anything is loaded.
    static void validate(List<OptionGroupRequest> requested, String path) {
        List<InvalidField> errors = new ArrayList<>();
        Set<Long> groupIds = new HashSet<>();
        Set<Long> optionIds = new HashSet<>();
        for (int i = 0; i < requested.size(); i++) {
            OptionGroupRequest g = requested.get(i);
            String prefix = path + "[" + i + "].";
            if (g.minSelect() > g.maxSelect()) {
                errors.add(new InvalidField(prefix + "minSelect", "MinAboveMax", "validation.option.minAboveMax"));
            } else if (g.maxSelect() > g.options().size()) {
                errors.add(
                        new InvalidField(prefix + "maxSelect", "MaxAboveOptions", "validation.option.maxAboveOptions"));
            }
            if (g.id() != null && !groupIds.add(g.id())) {
                errors.add(new InvalidField(prefix + "id", "Duplicate", "validation.ids.duplicate"));
            }
            for (int j = 0; j < g.options().size(); j++) {
                Long id = g.options().get(j).id();
                if (id != null && !optionIds.add(id)) {
                    errors.add(new InvalidField(
                            prefix + "options[" + j + "].id", "Duplicate", "validation.ids.duplicate"));
                }
            }
        }
        InvalidFieldsException.throwIfAny(errors);
    }

    // An id must belong to this product (a group) or to the group it is listed under (an option); anything
    // else, including ids of another product or shop, is 404 like an id that does not exist.
    // companyId null: a new product whose limits were checked by the caller.
    private void apply(Long companyId, long productId, List<OptionGroupRequest> requested) {
        Map<Long, OptionGroup> existingGroups = groups.findLiveByProduct(productId).stream()
                .collect(Collectors.toMap(OptionGroup::getId, Function.identity()));
        Map<Long, ProductOption> existingOptions = existingGroups.isEmpty()
                ? Map.of()
                : options.findLiveByGroups(existingGroups.keySet()).stream()
                        .collect(Collectors.toMap(ProductOption::getId, Function.identity()));
        for (OptionGroupRequest g : requested) {
            if (g.id() != null && !existingGroups.containsKey(g.id())) {
                throw notFound();
            }
            for (OptionRequest o : g.options()) {
                ProductOption existing = o.id() == null ? null : existingOptions.get(o.id());
                if (o.id() != null && (existing == null || !Objects.equals(existing.getOptionGroupId(), g.id()))) {
                    throw notFound();
                }
            }
        }
        if (companyId != null) {
            // After the 404 checks, before any write (fix-plan-B §3.1 order: 400, 404, 409, write).
            limits.replaceOptions(
                    companyId,
                    existingGroups.size(),
                    existingOptions.size(),
                    requested.size(),
                    requested.stream().mapToInt(g -> g.options().size()).sum());
        }
        Instant now = clock.instant();
        Set<Long> keptGroups = new HashSet<>();
        Set<Long> keptOptions = new HashSet<>();
        for (int i = 0; i < requested.size(); i++) {
            OptionGroupRequest g = requested.get(i);
            OptionGroup group = g.id() == null ? new OptionGroup(productId) : existingGroups.get(g.id());
            group.update(g.name(), g.nameEn(), g.minSelect(), g.maxSelect(), i);
            if (g.id() == null) {
                groups.save(group);
            }
            keptGroups.add(group.getId());
            for (int j = 0; j < g.options().size(); j++) {
                OptionRequest o = g.options().get(j);
                ProductOption option = o.id() == null ? new ProductOption(group.getId()) : existingOptions.get(o.id());
                option.update(o.name(), o.nameEn(), o.priceDeltaSatang(), o.available() == null || o.available(), j);
                if (o.id() == null) {
                    options.save(option);
                }
                keptOptions.add(option.getId());
            }
        }
        existingOptions.values().stream()
                .filter(o -> !keptOptions.contains(o.getId()))
                .forEach(o -> o.delete(now));
        existingGroups.values().stream()
                .filter(g -> !keptGroups.contains(g.getId()))
                .forEach(g -> g.delete(now));
    }

    private static OptionDto toDto(ProductOption o) {
        return new OptionDto(o.getId(), o.getName(), o.getNameEn(), o.getPriceDeltaSatang(), o.isAvailable());
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }
}
