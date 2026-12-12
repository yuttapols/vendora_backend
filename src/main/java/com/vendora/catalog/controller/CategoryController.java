package com.vendora.catalog.controller;

import com.vendora.catalog.dto.CategoryDto;
import com.vendora.catalog.dto.CategoryOrderRequest;
import com.vendora.catalog.dto.CategoryRequest;
import com.vendora.catalog.service.CategoryService;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.tenant.TenantContext;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/catalog/categories")
@PreAuthorize("hasRole('ADMIN_COMPANY')")
public class CategoryController {

    private final CategoryService categories;

    public CategoryController(CategoryService categories) {
        this.categories = categories;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
    public ApiResponse<List<CategoryDto>> list() {
        return ApiResponse.success(categories.list(TenantContext.require()));
    }

    @PostMapping
    public ApiResponse<CategoryDto> create(@Valid @RequestBody CategoryRequest body) {
        return ApiResponse.success(categories.create(TenantContext.require(), body), MessageKey.of("success.created"));
    }

    // Declared before /{id}; {id} is a Long, so "order" can never match it.
    @PutMapping("/order")
    public ApiResponse<List<CategoryDto>> reorder(@Valid @RequestBody CategoryOrderRequest body) {
        return ApiResponse.success(
                categories.reorder(TenantContext.require(), body.ids()), MessageKey.of("success.saved"));
    }

    @PutMapping("/{id}")
    public ApiResponse<CategoryDto> update(@PathVariable Long id, @Valid @RequestBody CategoryRequest body) {
        return ApiResponse.success(
                categories.update(TenantContext.require(), id, body), MessageKey.of("success.saved"));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        categories.delete(TenantContext.require(), id);
        return ApiResponse.success(null, MessageKey.of("success.deleted"));
    }
}
