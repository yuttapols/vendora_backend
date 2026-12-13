package com.vendora.catalog.controller;

import com.vendora.catalog.dto.AvailabilityDto;
import com.vendora.catalog.dto.AvailabilityRequest;
import com.vendora.catalog.dto.BulkRequest;
import com.vendora.catalog.dto.BulkResult;
import com.vendora.catalog.dto.OptionGroupsRequest;
import com.vendora.catalog.dto.ProductDto;
import com.vendora.catalog.dto.ProductFilter;
import com.vendora.catalog.dto.ProductImageDto;
import com.vendora.catalog.dto.ProductRequest;
import com.vendora.catalog.service.OptionGroupService;
import com.vendora.catalog.service.ProductImageService;
import com.vendora.catalog.service.ProductService;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.response.PageResponse;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import com.vendora.common.web.Text;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/admin/catalog/products")
@PreAuthorize("hasRole('ADMIN_COMPANY')")
public class ProductController {

    private final ProductService products;
    private final OptionGroupService optionGroups;
    private final ProductImageService images;

    public ProductController(ProductService products, OptionGroupService optionGroups, ProductImageService images) {
        this.products = products;
        this.optionGroups = optionGroups;
        this.images = images;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
    public ApiResponse<PageResponse<ProductDto>> list(
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) @Size(max = 100, message = "{validation.maxLength}") String q,
            @RequestParam(required = false) Boolean available,
            @RequestParam(required = false) Boolean lowStock,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "{validation.min}") int page,
            @RequestParam(defaultValue = "20")
                    @Min(value = 1, message = "{validation.min}")
                    @Max(value = 100, message = "{validation.max}")
                    int size,
            @RequestParam(required = false) String sort) {
        ProductFilter filter =
                new ProductFilter(categoryId, Text.trimToNull(q), available, Boolean.TRUE.equals(lowStock));
        return ApiResponse.success(products.list(TenantContext.require(), filter, sort, page, size));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
    public ApiResponse<ProductDto> get(@PathVariable Long id) {
        return ApiResponse.success(products.get(TenantContext.require(), id));
    }

    @PostMapping
    public ApiResponse<ProductDto> create(@Valid @RequestBody ProductRequest body) {
        return ApiResponse.success(products.create(TenantContext.require(), body), MessageKey.of("success.created"));
    }

    // Declared before /{id}; {id} is a Long, so "bulk" can never match it.
    @PostMapping("/bulk")
    public ApiResponse<BulkResult> bulk(@Valid @RequestBody BulkRequest body) {
        return ApiResponse.success(products.bulk(TenantContext.require(), body), MessageKey.of("success.saved"));
    }

    @PutMapping("/{id}")
    public ApiResponse<ProductDto> update(@PathVariable Long id, @Valid @RequestBody ProductRequest body) {
        return ApiResponse.success(products.update(TenantContext.require(), id, body), MessageKey.of("success.saved"));
    }

    @PatchMapping("/{id}/availability")
    @PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
    public ApiResponse<AvailabilityDto> availability(
            @PathVariable Long id, @Valid @RequestBody AvailabilityRequest body) {
        return ApiResponse.success(
                products.setAvailability(TenantContext.require(), id, body.available()),
                MessageKey.of("success.saved"));
    }

    @PutMapping("/{id}/option-groups")
    public ApiResponse<ProductDto> replaceOptionGroups(
            @PathVariable Long id, @Valid @RequestBody OptionGroupsRequest body) {
        return ApiResponse.success(
                optionGroups.replace(TenantContext.require(), id, body.version(), body.groups()),
                MessageKey.of("success.saved"));
    }

    // ADMIN_COMPANY only (class level). The file type is decided by its bytes, never by name or Content-Type.
    @PostMapping(path = "/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<ProductImageDto> image(
            @PathVariable Long id, @RequestParam(name = "file", required = false) MultipartFile file) {
        return ApiResponse.success(
                images.change(TenantContext.require(), SecurityUtils.current(), id, file),
                MessageKey.of("success.saved"));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        products.delete(TenantContext.require(), id);
        return ApiResponse.success(null, MessageKey.of("success.deleted"));
    }
}
