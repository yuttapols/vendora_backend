package com.vendora.auth.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.tenant.CompanyStatusCache;
import com.vendora.company.entity.CompanyStatus;
import com.vendora.staff.entity.User;
import com.vendora.staff.entity.UserRole;
import com.vendora.staff.entity.UserStatus;
import com.vendora.staff.repository.UserRepository;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class StaffPrincipalLoader implements PrincipalLoader {

    private final UserRepository users;
    private final CompanyStatusCache companyStatus;

    public StaffPrincipalLoader(UserRepository users, CompanyStatusCache companyStatus) {
        this.users = users;
        this.companyStatus = companyStatus;
    }

    @Override
    public PrincipalType type() {
        return PrincipalType.STAFF;
    }

    @Override
    public CurrentPrincipal loadActive(long principalId) {
        User user = users.findById(principalId).orElseThrow(() -> new BusinessException(ErrorCode.ACCOUNT_DISABLED));
        blockedReason(user).ifPresent(code -> {
            throw new BusinessException(code);
        });
        return principalOf(user);
    }

    Optional<ErrorCode> blockedReason(User user) {
        if (user.getStatus() != UserStatus.ACTIVE) {
            return Optional.of(ErrorCode.ACCOUNT_DISABLED);
        }
        if (user.getCompanyId() == null) {
            return Optional.empty();
        }
        if (user.getRole() == UserRole.ADMIN_COMPANY && user.getEmailVerifiedAt() == null) {
            return Optional.of(ErrorCode.EMAIL_NOT_VERIFIED);
        }
        return companyStatus.status(user.getCompanyId()) == CompanyStatus.SUSPENDED
                ? Optional.of(ErrorCode.COMPANY_SUSPENDED)
                : Optional.empty();
    }

    static CurrentPrincipal principalOf(User user) {
        return new CurrentPrincipal(
                PrincipalType.STAFF, user.getId(), user.getRole().name(), user.getCompanyId(), user.getTokenVersion());
    }
}
