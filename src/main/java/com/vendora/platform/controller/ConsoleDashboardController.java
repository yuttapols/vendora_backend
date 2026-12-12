package com.vendora.platform.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.platform.dto.ConsoleDashboardDto;
import com.vendora.platform.service.ConsoleStatsQuery;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/console/dashboard")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class ConsoleDashboardController {

    private final ConsoleStatsQuery stats;

    public ConsoleDashboardController(ConsoleStatsQuery stats) {
        this.stats = stats;
    }

    @GetMapping
    public ApiResponse<ConsoleDashboardDto> dashboard() {
        return ApiResponse.success(stats.dashboard());
    }
}
