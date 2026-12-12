package com.vendora.common.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class SecurityUtils {

    private SecurityUtils() {}

    public static CurrentPrincipal current() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CurrentPrincipal p) {
            return p;
        }
        throw new AuthenticationCredentialsNotFoundException("No authenticated principal");
    }

    public static long currentStaffId() {
        CurrentPrincipal p = current();
        if (p.type() != PrincipalType.STAFF) {
            throw new AccessDeniedException("Staff principal required");
        }
        return p.id();
    }

    public static long currentCompanyId() {
        Long companyId = current().companyId();
        if (companyId == null) {
            throw new AccessDeniedException("Principal has no company");
        }
        return companyId;
    }
}
