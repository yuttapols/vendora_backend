package com.vendora.platform.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import com.vendora.platform.dto.DailySalesRebuildRequest;
import com.vendora.report.dto.RebuildResult;
import com.vendora.report.service.DailySalesRebuild;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// Design ITER4 §5.3 R7 (BR-RP6): only SUPER_ADMIN rebuilds a shop's daily sales from its PAID payments.
@RestController
@RequestMapping("/api/v1/console/companies")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class ConsoleDailySalesController {

    private final DailySalesRebuild rebuild;

    public ConsoleDailySalesController(DailySalesRebuild rebuild) {
        this.rebuild = rebuild;
    }

    @PostMapping("/{id}/daily-sales/rebuild")
    public ApiResponse<RebuildResult> rebuild(
            @PathVariable long id, @Valid @RequestBody DailySalesRebuildRequest body) {
        return ApiResponse.success(rebuild.rebuild(id, body.from(), body.to()), MessageKey.of("success.saved"));
    }
}
