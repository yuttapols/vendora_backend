package com.vendora.ordering.controller;

import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.realtime.SseHub;
import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.TenantContext;
import com.vendora.common.web.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

// Every event of the shop for the back office boards (design ITER4 §4). Read with fetch and the Bearer header, so
// the usual JWT and tenant filters apply; the stream ends when the access token used to open it expires, and the
// client reconnects with its current token.
@RestController
@RequestMapping("/api/v1/admin/events")
public class AdminEventController {

    private final SseHub hub;
    private final ClientIpResolver clientIp;

    public AdminEventController(SseHub hub, ClientIpResolver clientIp) {
        this.hub = hub;
        this.clientIp = clientIp;
    }

    // Not transactional and touches no database: the stream lives for minutes and must not keep a connection.
    @GetMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN_COMPANY','EMPLOYEE')")
    @RateLimited(RateLimitRule.SSE_CONNECT)
    public ResponseEntity<SseEmitter> events(HttpServletRequest request) {
        SseEmitter emitter =
                hub.openShop(TenantContext.require(), clientIp.resolve(request), SecurityUtils.tokenExpiresAt());
        // no-transform and X-Accel-Buffering keep proxies from compressing or collecting the events.
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store, no-transform")
                .header("X-Accel-Buffering", "no")
                .body(emitter);
    }
}
