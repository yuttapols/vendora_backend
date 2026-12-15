package com.vendora.common.security;

import com.vendora.common.web.LogPaths;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

// Bad token stays anonymous: public routes still work, protected routes get 401 from the entry point.
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthFilter.class);
    static final String TOKEN_ERROR_ATTR = JwtAuthFilter.class.getName() + ".error";
    public static final String MDC_USER_ID = "userId";
    public static final String MDC_COMPANY_ID = "companyId";
    private static final String BEARER = "Bearer ";

    private final JwtService jwtService;
    private final TokenVersionCache tokenVersions;

    public JwtAuthFilter(JwtService jwtService, TokenVersionCache tokenVersions) {
        this.jwtService = jwtService;
        this.tokenVersions = tokenVersions;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER)) {
            chain.doFilter(request, response);
            return;
        }
        try {
            JwtService.Verified verified =
                    authenticate(header.substring(BEARER.length()).trim());
            CurrentPrincipal principal = verified.principal();
            UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                    principal, null, List.of(new SimpleGrantedAuthority(principal.authority())));
            // Read by SecurityUtils.tokenExpiresAt().
            authentication.setDetails(verified.expiresAt());
            SecurityContextHolder.getContext().setAuthentication(authentication);
            MDC.put(MDC_USER_ID, principal.logId());
            if (principal.companyId() != null) {
                MDC.put(MDC_COMPANY_ID, String.valueOf(principal.companyId()));
            }
        } catch (AuthenticationException e) {
            SecurityContextHolder.clearContext();
            request.setAttribute(TOKEN_ERROR_ATTR, e);
            log.info("Rejected bearer token on {} {}: {}", request.getMethod(), LogPaths.of(request), e.getMessage());
        }
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_USER_ID);
            MDC.remove(MDC_COMPANY_ID);
        }
    }

    private JwtService.Verified authenticate(String token) {
        JwtService.Verified verified = jwtService.verifyWithExpiry(token);
        CurrentPrincipal principal = verified.principal();
        if (tokenVersions.current(principal.type(), principal.id()) != principal.tokenVersion()) {
            throw new BadCredentialsException("Token version revoked");
        }
        return verified;
    }
}
