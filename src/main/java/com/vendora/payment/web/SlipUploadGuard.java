package com.vendora.payment.web;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimitService;
import com.vendora.common.tenant.TenantContext;
import com.vendora.common.web.ClientIpResolver;
import com.vendora.common.web.CookieRequestGuard;
import com.vendora.payment.service.SlipService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

// Every check of a slip upload that can be made before the file is read: uploads pass through a small /tmp, and an
// aspect on the controller would run only after the file is already there (design ITER3 §6.2).
@Component
public class SlipUploadGuard implements HandlerInterceptor {

    static final String PATH = "/api/v1/public/shops/*/bills/*/payments/*/slip";

    private static final int MAX_AT_ONCE = 6;
    private static final long RETRY_AFTER_SECONDS = 5;

    private final Semaphore uploads = new Semaphore(MAX_AT_ONCE);
    private final CookieRequestGuard cookieGuard;
    private final RateLimitService rateLimits;
    private final ClientIpResolver clientIp;
    private final SlipService slips;

    public SlipUploadGuard(
            CookieRequestGuard cookieGuard, RateLimitService rateLimits, ClientIpResolver clientIp, SlipService slips) {
        this.cookieGuard = cookieGuard;
        this.rateLimits = rateLimits;
        this.clientIp = clientIp;
        this.slips = slips;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        cookieGuard.require(request);
        long companyId = TenantContext.require();
        rateLimits.consume(RateLimitRule.SLIP_IP, clientIp.resolve(request) + ":" + companyId);
        Map<?, ?> path = (Map<?, ?>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        long paymentId = paymentId((String) path.get("paymentId"));
        if (!uploads.tryAcquire()) {
            throw new BusinessException(ErrorCode.RATE_LIMITED, Map.of("retryAfterSeconds", RETRY_AFTER_SECONDS));
        }
        boolean admitted = false;
        try {
            slips.admit(companyId, (String) path.get("billToken"), paymentId);
            admitted = true;
        } finally {
            if (!admitted) {
                uploads.release();
            }
        }
        return true;
    }

    // Called once for every preHandle that returned true.
    @Override
    public void afterCompletion(
            HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        uploads.release();
    }

    private static long paymentId(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
    }
}
