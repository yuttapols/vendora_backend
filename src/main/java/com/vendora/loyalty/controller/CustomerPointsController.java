package com.vendora.loyalty.controller;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import com.vendora.loyalty.dto.MyPoints;
import com.vendora.loyalty.service.CustomerPointsService;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// CP1 (design ITER6 §9.2). TenantFilter has already rejected a member token of another shop (ER-001-013); the
// member is the subject of the token, never a value from the request.
@RestController
@RequestMapping("/api/v1/customer/shops/{slug}/me/points")
@PreAuthorize("hasRole('CUSTOMER')")
public class CustomerPointsController {

    private final CustomerPointsService points;

    public CustomerPointsController(CustomerPointsService points) {
        this.points = points;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<MyPoints>> mine(
            @PathVariable String slug,
            @RequestParam(required = false) @Size(max = 100, message = "{validation.maxLength}") String cursor) {
        MyPoints mine =
                points.mine(TenantContext.require(), SecurityUtils.current().id(), cursor);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(mine));
    }
}
