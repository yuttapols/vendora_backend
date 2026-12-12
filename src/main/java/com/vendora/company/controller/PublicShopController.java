package com.vendora.company.controller;

import com.vendora.auth.service.GuestCookieService;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.tenant.TenantContext;
import com.vendora.company.dto.PublicShopDto;
import com.vendora.company.service.PublicShopService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/public/shops/{slug}")
public class PublicShopController {

    private final PublicShopService shops;
    private final GuestCookieService guests;

    public PublicShopController(PublicShopService shops, GuestCookieService guests) {
        this.shops = shops;
        this.guests = guests;
    }

    // TenantFilter has already turned the slug into the tenant.
    @GetMapping
    @PreAuthorize("permitAll()")
    @RateLimited(RateLimitRule.PUBLIC_GET)
    public ApiResponse<PublicShopDto> shop(
            @PathVariable String slug, HttpServletRequest request, HttpServletResponse response) {
        PublicShopDto shop = shops.shop(TenantContext.require());
        guests.ensure(request, response);
        return ApiResponse.success(shop);
    }
}
