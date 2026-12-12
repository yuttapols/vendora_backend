package com.vendora.platform.controller;

import com.vendora.common.notification.OutboxService;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.platform.dto.ConsoleSystemDto;
import com.vendora.platform.service.ConsoleStatsQuery;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/console")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class ConsoleSystemController {

    private final ConsoleStatsQuery stats;
    private final OutboxService outbox;

    public ConsoleSystemController(ConsoleStatsQuery stats, OutboxService outbox) {
        this.stats = stats;
        this.outbox = outbox;
    }

    @GetMapping("/system")
    public ApiResponse<ConsoleSystemDto> system() {
        return ApiResponse.success(stats.system());
    }

    @PostMapping("/outbox/{id}/retry")
    public ApiResponse<Void> retryOutbox(@PathVariable long id) {
        outbox.retryDead(id);
        return ApiResponse.success(null, MessageKey.of("success.default"));
    }
}
