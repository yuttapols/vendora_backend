package com.vendora.auth.service;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.tenant.CompanyStatus;
import com.vendora.common.tenant.CompanyStatusCache;
import com.vendora.staff.model.StaffAccount;
import com.vendora.staff.model.UserRole;
import com.vendora.staff.model.UserStatus;
import com.vendora.staff.service.UserAccountService;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class StaffPrincipalLoader implements PrincipalLoader {

    private final UserAccountService accounts;
    private final CompanyStatusCache companyStatus;

    public StaffPrincipalLoader(UserAccountService accounts, CompanyStatusCache companyStatus) {
        this.accounts = accounts;
        this.companyStatus = companyStatus;
    }

    @Override
    public PrincipalType type() {
        return PrincipalType.STAFF;
    }

    @Override
    public CurrentPrincipal loadActive(long principalId) {
        StaffAccount account =
                accounts.findById(principalId).orElseThrow(() -> new BusinessException(ErrorCode.ACCOUNT_DISABLED));
        blockedReason(account).ifPresent(code -> {
            throw new BusinessException(code);
        });
        return principalOf(account);
    }

    Optional<ErrorCode> blockedReason(StaffAccount account) {
        if (account.status() != UserStatus.ACTIVE) {
            return Optional.of(ErrorCode.ACCOUNT_DISABLED);
        }
        if (account.companyId() == null) {
            return Optional.empty();
        }
        if (account.role() == UserRole.ADMIN_COMPANY && account.emailVerifiedAt() == null) {
            return Optional.of(ErrorCode.EMAIL_NOT_VERIFIED);
        }
        return companyStatus.status(account.companyId()) == CompanyStatus.SUSPENDED
                ? Optional.of(ErrorCode.COMPANY_SUSPENDED)
                : Optional.empty();
    }

    static CurrentPrincipal principalOf(StaffAccount account) {
        return new CurrentPrincipal(
                PrincipalType.STAFF, account.id(), account.role().name(), account.companyId(), account.tokenVersion());
    }
}
