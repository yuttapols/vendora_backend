package com.vendora.platform.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.CursorResponse;
import com.vendora.platform.dto.AuditLogDto;
import com.vendora.platform.service.ConsoleAuditQuery;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/console/audit-logs")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class ConsoleAuditController {

    private final ConsoleAuditQuery audit;

    public ConsoleAuditController(ConsoleAuditQuery audit) {
        this.audit = audit;
    }

    // to is exclusive.
    @GetMapping
    public ApiResponse<CursorResponse<AuditLogDto>> list(
            @RequestParam(required = false) Long companyId,
            @RequestParam(required = false) @Size(max = 50, message = "{validation.maxLength}") String action,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) @Size(max = 100, message = "{validation.maxLength}") String cursor) {
        return ApiResponse.success(audit.list(companyId, action, from, to, cursor));
    }
}
