package com.vendora.catalog.service;

import com.vendora.catalog.dto.CategoryDto;
import com.vendora.catalog.dto.CategoryRequest;
import com.vendora.catalog.entity.Category;
import com.vendora.catalog.repository.CatalogQueries;
import com.vendora.catalog.repository.CategoryRepository;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// companyId comes from TenantContext; the JPA repository is scoped by @TenantId as well.
@Service
@Transactional
public class CategoryService {

    private final CategoryRepository categories;
    private final CatalogQueries queries;
    private final MenuCache menu;
    private final CatalogLimitGuard limits;
    private final Clock clock;

    public CategoryService(
            CategoryRepository categories,
            CatalogQueries queries,
            MenuCache menu,
            CatalogLimitGuard limits,
            Clock clock) {
        this.categories = categories;
        this.queries = queries;
        this.menu = menu;
        this.limits = limits;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<CategoryDto> list(long companyId) {
        return queries.categories(companyId);
    }

    // Two creates at the same moment may get the same sortOrder; id breaks the tie.
    public CategoryDto create(long companyId, CategoryRequest req) {
        boolean active = req.active() == null || req.active();
        limits.addCategory(companyId);
        Category category = Category.create(req.name(), req.nameEn(), active, queries.nextCategorySort(companyId));
        categories.saveAndFlush(category);
        menu.invalidateAfterCommit(companyId);
        return toDto(category, 0);
    }

    public CategoryDto update(long companyId, long id, CategoryRequest req) {
        if (req.active() == null) {
            throw new InvalidFieldsException(List.of(InvalidField.required("active")));
        }
        Category category = categories.findLive(id).orElseThrow(CategoryService::notFound);
        category.update(req.name(), req.nameEn(), req.active());
        categories.flush();
        menu.invalidateAfterCommit(companyId);
        return toDto(category, queries.liveProductCount(companyId, id));
    }

    public void delete(long companyId, long id) {
        Category category = categories.lockLive(id).orElseThrow(CategoryService::notFound);
        if (queries.liveProductCount(companyId, id) > 0) {
            throw new BusinessException(ErrorCode.CATEGORY_NOT_EMPTY);
        }
        category.delete(clock.instant());
        menu.invalidateAfterCommit(companyId);
    }

    // ids must list every live category exactly once. An id that is not ours is 404, like any other path.
    public List<CategoryDto> reorder(long companyId, List<Long> ids) {
        if (new HashSet<>(ids).size() != ids.size()) {
            throw invalidIds("validation.ids.duplicate");
        }
        Set<Long> live = queries.lockLiveCategoryIds(companyId);
        if (!live.containsAll(ids)) {
            throw notFound();
        }
        if (ids.size() != live.size()) {
            throw invalidIds("validation.ids.incomplete");
        }
        queries.reorderCategories(companyId, ids, clock.instant());
        menu.invalidateAfterCommit(companyId);
        return queries.categories(companyId);
    }

    private static CategoryDto toDto(Category c, long itemCount) {
        return new CategoryDto(c.getId(), c.getName(), c.getNameEn(), c.getSortOrder(), c.isActive(), itemCount);
    }

    private static InvalidFieldsException invalidIds(String messageKey) {
        return new InvalidFieldsException(List.of(new InvalidField("ids", "Invalid", messageKey)));
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }
}
