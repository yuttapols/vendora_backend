package com.vendora.platform.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.common.response.PageResponse;
import com.vendora.company.dto.CompanyAdminDto;
import com.vendora.company.dto.CompanyAdminPatch;
import com.vendora.company.service.CompanyAdminService;
import com.vendora.platform.dto.ConsoleCompanyDetail;
import com.vendora.platform.dto.ConsoleCompanyRow;
import com.vendora.platform.dto.ConsoleCreateCompanyRequest;
import com.vendora.platform.dto.SuspendRequest;
import com.vendora.platform.service.ConsoleCompanyQuery;
import com.vendora.platform.service.ConsoleService;
import com.vendora.staff.service.StaffService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/console/companies")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class ConsoleCompanyController {

    private final ConsoleCompanyQuery query;
    private final ConsoleService console;
    private final CompanyAdminService companies;
    private final StaffService staff;

    public ConsoleCompanyController(
            ConsoleCompanyQuery query, ConsoleService console, CompanyAdminService companies, StaffService staff) {
        this.query = query;
        this.console = console;
        this.companies = companies;
        this.staff = staff;
    }

    @GetMapping
    public ApiResponse<PageResponse<ConsoleCompanyRow>> list(
            @RequestParam(required = false) @Size(max = 100, message = "{validation.maxLength}") String q,
            @RequestParam(required = false)
                    @Pattern(regexp = "PENDING_VERIFICATION|ACTIVE|SUSPENDED", message = "{validation.oneOf}")
                    String status,
            @RequestParam(required = false)
                    @Pattern(regexp = "RETAIL_QUEUE|DINE_IN_TABLE", message = "{validation.oneOf}")
                    String shopType,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "{validation.min}") int page,
            @RequestParam(defaultValue = "20")
                    @Min(value = 1, message = "{validation.min}")
                    @Max(value = 100, message = "{validation.max}")
                    int size) {
        return ApiResponse.success(query.list(q, status, shopType, page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<ConsoleCompanyDetail> detail(@PathVariable long id) {
        return ApiResponse.success(console.detail(id));
    }

    @PostMapping
    public ApiResponse<CompanyAdminDto> create(@Valid @RequestBody ConsoleCreateCompanyRequest body) {
        return ApiResponse.success(console.create(body), MessageKey.of("success.created"));
    }

    @PatchMapping("/{id}")
    public ApiResponse<CompanyAdminDto> patch(@PathVariable long id, @Valid @RequestBody CompanyAdminPatch body) {
        return ApiResponse.success(companies.patch(id, body), MessageKey.of("success.saved"));
    }

    @PostMapping("/{id}/suspend")
    public ApiResponse<Void> suspend(@PathVariable long id, @Valid @RequestBody SuspendRequest body) {
        companies.suspend(id, body.reason());
        return ApiResponse.success(null, MessageKey.of("success.company.suspended"));
    }

    @PostMapping("/{id}/activate")
    public ApiResponse<Void> activate(@PathVariable long id) {
        companies.activate(id);
        return ApiResponse.success(null, MessageKey.of("success.company.activated"));
    }

    @PostMapping("/{id}/owner/reset-password")
    public ApiResponse<Void> resetOwnerPassword(@PathVariable long id) {
        staff.sendOwnerPasswordReset(id);
        return ApiResponse.success(null, MessageKey.of("success.email.sent"));
    }
}
