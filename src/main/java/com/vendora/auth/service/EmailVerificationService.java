package com.vendora.auth.service;

import com.vendora.auth.dto.LoginResponse;
import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.ActionPurpose;
import com.vendora.common.security.ActionTokenService;
import com.vendora.common.security.ActionTokenService.ActionTokenClaim;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.web.ClientIpResolver.ClientInfo;
import com.vendora.company.service.CompanyLifecycleService;
import com.vendora.staff.model.StaffAccount;
import com.vendora.staff.service.UserAccountService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class EmailVerificationService {

    private final ActionTokenService actionTokens;
    private final UserAccountService accounts;
    private final CompanyLifecycleService companies;
    private final StaffPrincipalLoader principals;
    private final StaffAuthService sessions;
    private final AuditLogService audit;
    private final TransactionTemplate tx;

    public EmailVerificationService(
            ActionTokenService actionTokens,
            UserAccountService accounts,
            CompanyLifecycleService companies,
            StaffPrincipalLoader principals,
            StaffAuthService sessions,
            AuditLogService audit,
            PlatformTransactionManager txManager) {
        this.actionTokens = actionTokens;
        this.accounts = accounts;
        this.companies = companies;
        this.principals = principals;
        this.sessions = sessions;
        this.audit = audit;
        this.tx = new TransactionTemplate(txManager);
    }

    // BR-C4. The owner is signed in right away to continue with the setup wizard.
    public LoginResponse verify(String token, ClientInfo client) {
        return tx.execute(status -> {
            ActionTokenClaim claim = actionTokens.consume(token, ActionPurpose.VERIFY_EMAIL);
            StaffAccount account = accounts.findById(claim.principalId())
                    .filter(a -> claim.type() == PrincipalType.STAFF && a.companyId() != null)
                    .orElseThrow(() -> new BusinessException(ErrorCode.ACTION_TOKEN_INVALID));
            account = accounts.markEmailVerified(account.id());
            CurrentPrincipal principal = StaffPrincipalLoader.principalOf(account);
            if (companies.activatePending(account.companyId())) {
                audit.recordAs(
                        principal,
                        AuditAction.COMPANY_ACTIVATED,
                        account.companyId(),
                        "COMPANY",
                        account.companyId(),
                        null);
            }
            principals.blockedReason(account).ifPresent(code -> {
                throw new BusinessException(code);
            });
            return sessions.newSession(account, principal, client);
        });
    }
}
