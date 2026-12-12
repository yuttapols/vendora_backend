package com.vendora.auth.service;

import com.vendora.auth.dto.LoginResponse;
import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.notification.EmailLinks;
import com.vendora.common.notification.EmailTemplate;
import com.vendora.common.notification.OutboxService;
import com.vendora.common.security.ActionPurpose;
import com.vendora.common.security.ActionTokenService;
import com.vendora.common.security.ActionTokenService.ActionTokenClaim;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.PasswordPolicy;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.security.SessionRevoker;
import com.vendora.common.web.ClientIpResolver.ClientInfo;
import com.vendora.staff.model.StaffAccount;
import com.vendora.staff.model.UserStatus;
import com.vendora.staff.service.UserAccountService;
import java.util.Locale;
import java.util.Map;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class StaffPasswordService {

    private final UserAccountService accounts;
    private final StaffAuthService sessions;
    private final LoginAttemptService attempts;
    private final SessionRevoker revoker;
    private final ActionTokenService actionTokens;
    private final PasswordPolicy policy;
    private final PasswordEncoder passwordEncoder;
    private final OutboxService outbox;
    private final EmailLinks links;
    private final AuditLogService audit;
    private final TransactionTemplate tx;

    public StaffPasswordService(
            UserAccountService accounts,
            StaffAuthService sessions,
            LoginAttemptService attempts,
            SessionRevoker revoker,
            ActionTokenService actionTokens,
            PasswordPolicy policy,
            PasswordEncoder passwordEncoder,
            OutboxService outbox,
            EmailLinks links,
            AuditLogService audit,
            PlatformTransactionManager txManager) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.attempts = attempts;
        this.revoker = revoker;
        this.actionTokens = actionTokens;
        this.policy = policy;
        this.passwordEncoder = passwordEncoder;
        this.outbox = outbox;
        this.links = links;
        this.audit = audit;
        this.tx = new TransactionTemplate(txManager);
    }

    // Wrong current passwords count towards the login lock, so a stolen session cannot guess forever.
    public LoginResponse change(CurrentPrincipal principal, String current, String next, ClientInfo client) {
        StaffAccount account =
                accounts.findById(principal.id()).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        String emailLower = account.email().toLowerCase(Locale.ROOT);
        attempts.checkNotLocked(emailLower, client.ip());
        if (!passwordEncoder.matches(current, account.passwordHash())) {
            attempts.recordFailure(emailLower, client.ip());
            throw new BusinessException(ErrorCode.CURRENT_PASSWORD_WRONG);
        }
        policy.validate(next, account.email());
        String hash = passwordEncoder.encode(next);
        LoginResponse session = tx.execute(status -> {
            int version = replacePassword(account, hash, AuditAction.PASSWORD_CHANGED, principal);
            CurrentPrincipal renewed = new CurrentPrincipal(
                    principal.type(), principal.id(), principal.role(), principal.companyId(), version);
            return sessions.newSession(account, renewed, client);
        });
        attempts.reset(emailLower);
        return session;
    }

    // Same answer for unknown emails; the caller never learns whether an account exists.
    @Transactional
    public void forgot(String email) {
        accounts.findByEmail(email).filter(a -> a.status() == UserStatus.ACTIVE).ifPresent(a -> {
            String token = actionTokens.create(PrincipalType.STAFF, a.id(), ActionPurpose.RESET_PASSWORD);
            outbox.enqueue(
                    a.companyId(),
                    EmailTemplate.RESET_PASSWORD,
                    a.email(),
                    a.locale(),
                    Map.of("name", a.fullName(), "link", links.resetStaffPassword(token)));
        });
    }

    public void reset(String token, String next) {
        String emailLower = tx.execute(status -> {
            ActionTokenClaim claim = actionTokens.consume(token, ActionPurpose.RESET_PASSWORD);
            StaffAccount account = accounts.findById(claim.principalId())
                    .filter(a -> claim.type() == PrincipalType.STAFF && a.status() == UserStatus.ACTIVE)
                    .orElseThrow(() -> new BusinessException(ErrorCode.ACTION_TOKEN_INVALID));
            policy.validate(next, account.email());
            replacePassword(
                    account,
                    passwordEncoder.encode(next),
                    AuditAction.PASSWORD_RESET,
                    StaffPrincipalLoader.principalOf(account));
            return account.email().toLowerCase(Locale.ROOT);
        });
        attempts.reset(emailLower);
    }

    private int replacePassword(StaffAccount account, String hash, AuditAction action, CurrentPrincipal actor) {
        accounts.changePassword(account.id(), hash);
        audit.recordAs(actor, action, account.companyId(), "USER", account.id(), null);
        return revoker.revokeAll(PrincipalType.STAFF, account.id());
    }
}
