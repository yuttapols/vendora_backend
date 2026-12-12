package com.vendora.auth.service;

import com.vendora.auth.dto.LoginResponse;
import com.vendora.auth.service.ActionTokenService.ActionTokenClaim;
import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.notification.EmailLinks;
import com.vendora.common.notification.EmailTemplate;
import com.vendora.common.notification.OutboxService;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.PasswordPolicy;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.security.TokenVersionCache;
import com.vendora.common.web.ClientIpResolver.ClientInfo;
import com.vendora.staff.entity.User;
import com.vendora.staff.entity.UserStatus;
import com.vendora.staff.repository.UserRepository;
import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class StaffPasswordService {

    private final UserRepository users;
    private final StaffAuthService sessions;
    private final LoginAttemptService attempts;
    private final RefreshTokenService refreshTokens;
    private final TokenVersionCache tokenVersions;
    private final ActionTokenService actionTokens;
    private final PasswordPolicy policy;
    private final PasswordEncoder passwordEncoder;
    private final OutboxService outbox;
    private final EmailLinks links;
    private final AuditLogService audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public StaffPasswordService(
            UserRepository users,
            StaffAuthService sessions,
            LoginAttemptService attempts,
            RefreshTokenService refreshTokens,
            TokenVersionCache tokenVersions,
            ActionTokenService actionTokens,
            PasswordPolicy policy,
            PasswordEncoder passwordEncoder,
            OutboxService outbox,
            EmailLinks links,
            AuditLogService audit,
            Clock clock,
            PlatformTransactionManager txManager) {
        this.users = users;
        this.sessions = sessions;
        this.attempts = attempts;
        this.refreshTokens = refreshTokens;
        this.tokenVersions = tokenVersions;
        this.actionTokens = actionTokens;
        this.policy = policy;
        this.passwordEncoder = passwordEncoder;
        this.outbox = outbox;
        this.links = links;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
    }

    // Wrong current passwords count towards the login lock, so a stolen session cannot guess forever.
    public LoginResponse change(CurrentPrincipal principal, String current, String next, ClientInfo client) {
        User user = users.findById(principal.id()).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        String emailLower = user.getEmail().toLowerCase(Locale.ROOT);
        attempts.checkNotLocked(emailLower, client.ip());
        if (!passwordEncoder.matches(current, user.getPasswordHash())) {
            attempts.recordFailure(emailLower, client.ip());
            throw new BusinessException(ErrorCode.CURRENT_PASSWORD_WRONG);
        }
        policy.validate(next, user.getEmail());
        String hash = passwordEncoder.encode(next);
        LoginResponse session = tx.execute(status -> {
            int version = replacePassword(user, hash, AuditAction.PASSWORD_CHANGED, principal);
            CurrentPrincipal renewed = new CurrentPrincipal(
                    principal.type(), principal.id(), principal.role(), principal.companyId(), version);
            return sessions.newSession(user, renewed, client);
        });
        attempts.reset(emailLower);
        return session;
    }

    // Same answer for unknown emails; the caller never learns whether an account exists.
    @Transactional
    public void forgot(String email) {
        users.findByEmailIgnoreCase(email.toLowerCase(Locale.ROOT))
                .filter(u -> u.getStatus() == UserStatus.ACTIVE)
                .ifPresent(u -> {
                    String token = actionTokens.create(PrincipalType.STAFF, u.getId(), ActionPurpose.RESET_PASSWORD);
                    outbox.enqueue(
                            u.getCompanyId(),
                            EmailTemplate.RESET_PASSWORD,
                            u.getEmail(),
                            u.getLocale(),
                            Map.of("name", u.getFullName(), "link", links.resetStaffPassword(token)));
                });
    }

    public void reset(String token, String next) {
        String emailLower = tx.execute(status -> {
            ActionTokenClaim claim = actionTokens.consume(token, ActionPurpose.RESET_PASSWORD);
            User user = users.findById(claim.principalId())
                    .filter(u -> claim.type() == PrincipalType.STAFF && u.getStatus() == UserStatus.ACTIVE)
                    .orElseThrow(() -> new BusinessException(ErrorCode.ACTION_TOKEN_INVALID));
            policy.validate(next, user.getEmail());
            replacePassword(
                    user,
                    passwordEncoder.encode(next),
                    AuditAction.PASSWORD_RESET,
                    StaffPrincipalLoader.principalOf(user));
            return user.getEmail().toLowerCase(Locale.ROOT);
        });
        attempts.reset(emailLower);
    }

    private int replacePassword(User user, String hash, AuditAction action, CurrentPrincipal actor) {
        users.updatePassword(user.getId(), hash, clock.instant());
        refreshTokens.revokeAll(PrincipalType.STAFF, user.getId());
        audit.recordAs(actor, action, user.getCompanyId(), "USER", user.getId(), null);
        return tokenVersions.bump(PrincipalType.STAFF, user.getId());
    }
}
