package com.vendora.common.web;

import com.vendora.common.i18n.SupportedLocales;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

// Sets requestId / client info in MDC and the request language for everything downstream (including security errors).
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String HEADER_REQUEST_ID = "X-Request-Id";
    public static final String HEADER_CLIENT = "X-Client";
    public static final String HEADER_CLIENT_VERSION = "X-Client-Version";
    public static final String MDC_REQUEST_ID = "requestId";
    public static final String MDC_CLIENT = "client";
    public static final String MDC_CLIENT_VERSION = "clientVersion";

    private static final Pattern REQUEST_ID = Pattern.compile("^[0-9A-Za-z-]{8,64}$");
    private static final Pattern CLIENT_VERSION = Pattern.compile("^[0-9A-Za-z.+-]{1,32}$");
    private static final Set<String> CLIENTS = Set.of("backoffice", "storefront", "native");

    private final Clock clock;

    public RequestIdFilter(Clock clock) {
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = request.getHeader(HEADER_REQUEST_ID);
        if (requestId == null || !REQUEST_ID.matcher(requestId).matches()) {
            requestId = Ulid.next(clock.millis());
        }
        String client = request.getHeader(HEADER_CLIENT);
        String version = request.getHeader(HEADER_CLIENT_VERSION);
        Locale locale =
                SupportedLocales.firstSupported(request.getLocales(), request.getHeader("Accept-Language") != null);

        MDC.put(MDC_REQUEST_ID, requestId);
        MDC.put(MDC_CLIENT, client != null && CLIENTS.contains(client) ? client : "unknown");
        if (version != null && CLIENT_VERSION.matcher(version).matches()) {
            MDC.put(MDC_CLIENT_VERSION, version);
        }
        LocaleContextHolder.setLocale(locale);
        response.setHeader(HEADER_REQUEST_ID, requestId);
        response.setHeader("Content-Language", locale.getLanguage());
        try {
            chain.doFilter(request, response);
        } finally {
            LocaleContextHolder.resetLocaleContext();
            MDC.clear();
        }
    }
}
