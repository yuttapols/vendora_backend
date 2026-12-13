package com.vendora.catalog.controller;

import com.vendora.catalog.dto.MenuDto;
import com.vendora.catalog.service.MenuService;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.tenant.TenantContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// Read-only storefront menu (design §2.6). TenantFilter has already turned the slug into the tenant.
@RestController
@RequestMapping("/api/v1/public/shops/{slug}/menu")
public class PublicMenuController {

    private final MenuService menus;

    public PublicMenuController(MenuService menus) {
        this.menus = menus;
    }

    // no-cache: browsers and proxies must ask every time, so a change shows within 5 seconds (design §5, C3).
    @GetMapping
    @PreAuthorize("permitAll()")
    @RateLimited(RateLimitRule.PUBLIC_GET)
    public ApiResponse<MenuDto> menu(
            @PathVariable String slug,
            @RequestParam(required = false) String locale,
            HttpServletRequest request,
            HttpServletResponse response) {
        MenuDto menu = menus.menu(
                TenantContext.require(),
                locale,
                request.getHeader(HttpHeaders.ACCEPT_LANGUAGE) == null ? null : request.getLocales());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache");
        return ApiResponse.success(menu);
    }
}
