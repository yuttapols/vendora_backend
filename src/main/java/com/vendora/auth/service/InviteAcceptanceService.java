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
import com.vendora.common.security.PasswordPolicy;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.web.ClientIpResolver.ClientInfo;
import com.vendora.staff.model.StaffAccount;
import com.vendora.staff.model.UserStatus;
import com.vendora.staff.service.UserAccountService;
import java.util.Map;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class InviteAcceptanceService {

    private final ActionTokenService actionTokens;
    private final UserAccountService accounts;
    private final StaffPrincipalLoader principals;
    private final StaffAuthService sessions;
    private final PasswordPolicy policy;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService audit;
    private final TransactionTemplate tx;

    public InviteAcceptanceService(
            ActionTokenService actionTokens,
            UserAccountService accounts,
            StaffPrincipalLoader principals,
            StaffAuthService sessions,
            PasswordPolicy policy,
            PasswordEncoder passwordEncoder,
            AuditLogService audit,
            PlatformTransactionManager txManager) {
        this.actionTokens = actionTokens;
        this.accounts = accounts;
        this.principals = principals;
        this.sessions = sessions;
        this.policy = policy;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.tx = new TransactionTemplate(txManager);
    }

    // A failed policy check rolls back, so the link stays usable.
    public LoginResponse accept(String token, String fullName, String password, ClientInfo client) {
        return tx.execute(status -> {
            ActionTokenClaim claim = actionTokens.consume(token, ActionPurpose.INVITE);
            StaffAccount invited = accounts.findById(claim.principalId())
                    .filter(a -> claim.type() == PrincipalType.STAFF && a.status() == UserStatus.INVITED)
                    .orElseThrow(() -> new BusinessException(ErrorCode.ACTION_TOKEN_INVALID));
            policy.validate(password, invited.email());
            StaffAccount account = accounts.acceptInvite(invited.id(), fullName, passwordEncoder.encode(password));
            CurrentPrincipal principal = StaffPrincipalLoader.principalOf(account);
            principals.blockedReason(account).ifPresent(code -> {
                throw new BusinessException(code);
            });
            audit.recordAs(
                    principal,
                    AuditAction.STAFF_UPDATED,
                    account.companyId(),
                    "USER",
                    account.id(),
                    Map.of("status", UserStatus.ACTIVE.name()));
            return sessions.newSession(account, principal, client);
        });
    }
}
