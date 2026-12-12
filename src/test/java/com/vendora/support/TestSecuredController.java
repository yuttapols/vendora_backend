package com.vendora.support;

import com.vendora.common.response.ApiResponse;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TestSecuredController {

    @GetMapping({"/api/v1/admin/__test/me", "/api/v1/console/__test/me", "/api/v1/customer/shops/{slug}/__test/me"})
    ApiResponse<Map<String, Object>> me() {
        return ApiResponse.success(Map.of(
                "principalId", SecurityUtils.current().id(),
                "tenant", TenantContext.current().orElse(-1L)));
    }

    @GetMapping("/api/v1/public/shops/{slug}/__test/tenant")
    ApiResponse<Map<String, Object>> publicTenant() {
        return ApiResponse.success(Map.of("tenant", TenantContext.current().orElse(-1L)));
    }
}
