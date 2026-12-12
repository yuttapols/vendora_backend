package com.vendora.auth.service;

import com.vendora.auth.dto.LoginResponse;
import com.vendora.auth.service.ActionTokenService.ActionTokenClaim;
import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.web.ClientIpResolver.ClientInfo;
import com.vendora.company.service.CompanyLifecycleService;
import com.vendora.staff.entity.User;
import com.vendora.staff.repository.UserRepository;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class EmailVerificationService {

    private final ActionTokenService actionTokens;
    private final UserRepository users;
    private final CompanyLifecycleService companies;
    private final StaffPrincipalLoader principals;
    private final StaffAuthService sessions;
    private final AuditLogService audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public EmailVerificationService(
            ActionTokenService actionTokens,
            UserRepository users,
            CompanyLifecycleService companies,
            StaffPrincipalLoader principals,
            StaffAuthService sessions,
            AuditLogService audit,
            Clock clock,
            PlatformTransactionManager txManager) {
        this.actionTokens = actionTokens;
        this.users = users;
        this.companies = companies;
        this.principals = principals;
        this.sessions = sessions;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
    }

    // BR-C4. The owner is signed in right away to continue with the setup wizard.
    public LoginResponse verify(String token, ClientInfo client) {
        return tx.execute(status -> {
            ActionTokenClaim claim = actionTokens.consume(token, ActionPurpose.VERIFY_EMAIL);
            User user = users.findById(claim.principalId())
                    .filter(u -> claim.type() == PrincipalType.STAFF && u.getCompanyId() != null)
                    .orElseThrow(() -> new BusinessException(ErrorCode.ACTION_TOKEN_INVALID));
            user.markEmailVerified(clock.instant());
            CurrentPrincipal principal = StaffPrincipalLoader.principalOf(user);
            if (companies.activatePending(user.getCompanyId())) {
                audit.recordAs(
                        principal,
                        AuditAction.COMPANY_ACTIVATED,
                        user.getCompanyId(),
                        "COMPANY",
                        user.getCompanyId(),
                        null);
            }
            principals.blockedReason(user).ifPresent(code -> {
                throw new BusinessException(code);
            });
            return sessions.newSession(user, principal, client);
        });
    }
}
