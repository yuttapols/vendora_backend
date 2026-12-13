package com.vendora.ordering.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import com.vendora.ordering.dto.TableBulkRequest;
import com.vendora.ordering.dto.TableDto;
import com.vendora.ordering.dto.TableOrderingRequest;
import com.vendora.ordering.dto.TableQrDto;
import com.vendora.ordering.dto.TableRequest;
import com.vendora.ordering.service.TableService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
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

// Class level is ADMIN_COMPANY; what an employee may do is opened per method.
@RestController
@RequestMapping("/api/v1/admin/tables")
@PreAuthorize("hasRole('ADMIN_COMPANY')")
public class TableController {

    private final TableService tables;

    public TableController(TableService tables) {
        this.tables = tables;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
    public ApiResponse<List<TableDto>> list() {
        return ApiResponse.success(tables.list(TenantContext.require()));
    }

    @PostMapping
    public ApiResponse<TableDto> create(@Valid @RequestBody TableRequest body) {
        return ApiResponse.success(tables.create(TenantContext.require(), body), MessageKey.of("success.created"));
    }

    @PostMapping("/bulk")
    public ApiResponse<List<TableDto>> createMany(@Valid @RequestBody TableBulkRequest body) {
        return ApiResponse.success(tables.createMany(TenantContext.require(), body), MessageKey.of("success.created"));
    }

    @PutMapping("/{id}")
    public ApiResponse<TableDto> update(@PathVariable Long id, @Valid @RequestBody TableRequest body) {
        return ApiResponse.success(tables.update(TenantContext.require(), id, body), MessageKey.of("success.saved"));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        tables.delete(TenantContext.require(), id);
        return ApiResponse.success(null, MessageKey.of("success.deleted"));
    }

    @PostMapping("/{id}/regenerate-qr")
    public ResponseEntity<ApiResponse<TableQrDto>> regenerateQr(@PathVariable Long id) {
        return noStore(
                ApiResponse.success(tables.regenerateQr(TenantContext.require(), id), MessageKey.of("success.saved")));
    }

    @PatchMapping("/{id}/ordering")
    @PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
    public ApiResponse<TableDto> setOrdering(@PathVariable Long id, @Valid @RequestBody TableOrderingRequest body) {
        return ApiResponse.success(
                tables.setOrdering(TenantContext.require(), id, body.enabled()), MessageKey.of("success.saved"));
    }

    @PostMapping("/{id}/open-bill")
    @PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
    public ApiResponse<TableDto> openBill(@PathVariable Long id) {
        return ApiResponse.success(
                tables.openBill(TenantContext.require(), SecurityUtils.currentStaffId(), id),
                MessageKey.of("success.saved"));
    }

    @PostMapping("/{id}/close-bill")
    @PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
    public ApiResponse<TableDto> closeEmptyBill(@PathVariable Long id) {
        return ApiResponse.success(tables.closeEmptyBill(TenantContext.require(), id), MessageKey.of("success.saved"));
    }

    @GetMapping("/qr-sheet")
    public ResponseEntity<ApiResponse<List<TableQrDto>>> qrSheet(
            @RequestParam(required = false) @Size(max = 100, message = "{validation.size}") List<Long> ids) {
        return noStore(ApiResponse.success(tables.qrSheet(TenantContext.require(), ids)));
    }

    // The QR token in the body is the key to a table.
    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
