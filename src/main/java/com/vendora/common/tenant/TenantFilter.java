package com.vendora.common.tenant;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.JwtAuthFilter;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.web.ApiErrorWriter;
import com.vendora.company.entity.CompanyStatus;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.PathContainer;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

// Runs after authorization (doc 05 §4.2): picks the tenant per request and clears it afterwards.
public class TenantFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(TenantFilter.class);
    private static final PathPattern ADMIN = PathPatternParser.defaultInstance.parse("/api/v1/admin/**");
    private static final PathPattern PUBLIC_SHOP =
            PathPatternParser.defaultInstance.parse("/api/v1/public/shops/{slug}/**");
    private static final PathPattern CUSTOMER_SHOP =
            PathPatternParser.defaultInstance.parse("/api/v1/customer/shops/{slug}/**");

    private final CompanyStatusCache companyStatus;
    private final ShopSlugResolver slugResolver;
    private final ApiErrorWriter writer;

    public TenantFilter(CompanyStatusCache companyStatus, ShopSlugResolver slugResolver, ApiErrorWriter writer) {
        this.companyStatus = companyStatus;
        this.slugResolver = slugResolver;
        this.writer = writer;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        PathContainer path = PathContainer.parsePath(
                request.getRequestURI().substring(request.getContextPath().length()));
        Long tenant;
        try {
            tenant = resolve(path, principal());
        } catch (BusinessException e) {
            log.warn(
                    "Tenant check failed {} on {} {}",
                    e.errorCode().code(),
                    request.getMethod(),
                    request.getRequestURI());
            writer.writeBusiness(response, e.errorCode());
            return;
        } catch (MissingCompanyException e) {
            writer.writeSystem(response, HttpStatus.FORBIDDEN);
            return;
        }
        if (tenant == null) {
            chain.doFilter(request, response);
            return;
        }
        TenantContext.set(tenant);
        MDC.put(JwtAuthFilter.MDC_COMPANY_ID, String.valueOf(tenant));
        try {
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
            MDC.remove(JwtAuthFilter.MDC_COMPANY_ID);
        }
    }

    private Long resolve(PathContainer path, CurrentPrincipal principal) {
        if (ADMIN.matches(path)) {
            if (principal == null || principal.companyId() == null) {
                throw new MissingCompanyException();
            }
            CompanyStatus status = companyStatus.status(principal.companyId());
            if (status == CompanyStatus.SUSPENDED) {
                throw new BusinessException(ErrorCode.COMPANY_SUSPENDED);
            }
            if (status == CompanyStatus.PENDING_VERIFICATION) {
                throw new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED);
            }
            return principal.companyId();
        }
        PathPattern.PathMatchInfo customer = CUSTOMER_SHOP.matchAndExtract(path);
        if (customer != null) {
            long companyId = companyOf(customer);
            if (principal != null
                    && (principal.type() != PrincipalType.CUSTOMER
                            || !Objects.equals(principal.companyId(), companyId))) {
                throw new BusinessException(ErrorCode.TENANT_MISMATCH);
            }
            return companyId;
        }
        PathPattern.PathMatchInfo publicShop = PUBLIC_SHOP.matchAndExtract(path);
        if (publicShop != null) {
            return companyOf(publicShop);
        }
        return null;
    }

    private long companyOf(PathPattern.PathMatchInfo match) {
        return slugResolver
                .companyIdOf(match.getUriVariables().get("slug"))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private static CurrentPrincipal principal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof CurrentPrincipal p ? p : null;
    }

    private static final class MissingCompanyException extends RuntimeException {
        MissingCompanyException() {
            super(null, null, false, false);
        }
    }
}
