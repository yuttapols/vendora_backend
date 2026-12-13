package com.vendora.ordering.controller;

import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimited;
import com.vendora.common.realtime.SseHub;
import com.vendora.common.tenant.TenantContext;
import com.vendora.common.web.ClientIpResolver;
import com.vendora.ordering.service.BillAccess;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

// "Something changed" signals for the page of a bill; the page loads the new state itself (design ITER3 §7).
@RestController
@RequestMapping("/api/v1/public/shops/{slug}/bills/{billToken}/events")
public class BillStreamController {

    private final BillAccess bills;
    private final SseHub hub;
    private final ClientIpResolver clientIp;

    public BillStreamController(BillAccess bills, SseHub hub, ClientIpResolver clientIp) {
        this.bills = bills;
        this.hub = hub;
        this.clientIp = clientIp;
    }

    // Not transactional: requireId gives its connection back before the stream opens.
    @GetMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("permitAll()")
    @RateLimited(RateLimitRule.SSE_CONNECT)
    public ResponseEntity<SseEmitter> events(
            @PathVariable String slug, @PathVariable String billToken, HttpServletRequest request) {
        long companyId = TenantContext.require();
        long billId = bills.requireId(companyId, billToken);
        SseEmitter emitter = hub.open(companyId, billId, clientIp.resolve(request));
        // no-transform and X-Accel-Buffering keep proxies from compressing or collecting the events.
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store, no-transform")
                .header("X-Accel-Buffering", "no")
                .body(emitter);
    }
}
