package com.vendora.auth.service;

import com.vendora.auth.dto.CustomerLoginResponse;
import com.vendora.auth.dto.CustomerMeDto;
import com.vendora.auth.dto.CustomerRegisterRequest;
import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.config.VendoraProperties;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.notification.EmailLinks;
import com.vendora.common.notification.EmailTemplate;
import com.vendora.common.notification.OutboxService;
import com.vendora.common.security.ActionPurpose;
import com.vendora.common.security.ActionTokenService;
import com.vendora.common.security.ActionTokenService.ActionTokenClaim;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.JwtService;
import com.vendora.common.security.PasswordPolicy;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.security.SessionRevoker;
import com.vendora.common.web.ClientIpResolver.ClientInfo;
import com.vendora.company.dto.CompanySummaryDto;
import com.vendora.company.service.CompanyQueryService;
import com.vendora.loyalty.model.CustomerAccount;
import com.vendora.loyalty.service.CustomerAccountService;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

// Members belong to one shop (BR-U5); companyId is always the shop of the URL.
@Service
public class CustomerAuthService {

    private final CustomerAccountService customers;
    private final CompanyQueryService companies;
    private final LoginAttemptService attempts;
    private final RefreshTokenService refreshTokens;
    private final SessionRevoker revoker;
    private final ActionTokenService actionTokens;
    private final JwtService jwtService;
    private final PasswordPolicy policy;
    private final PasswordEncoder passwordEncoder;
    private final OutboxService outbox;
    private final EmailLinks links;
    private final AuditLogService audit;
    private final TransactionTemplate tx;
    private final long accessTtlSeconds;
    private final String dummyHash;

    public CustomerAuthService(
            CustomerAccountService customers,
            CompanyQueryService companies,
            LoginAttemptService attempts,
            RefreshTokenService refreshTokens,
            SessionRevoker revoker,
            ActionTokenService actionTokens,
            JwtService jwtService,
            PasswordPolicy policy,
            PasswordEncoder passwordEncoder,
            OutboxService outbox,
            EmailLinks links,
            AuditLogService audit,
            PlatformTransactionManager txManager,
            VendoraProperties props) {
        this.customers = customers;
        this.companies = companies;
        this.attempts = attempts;
        this.refreshTokens = refreshTokens;
        this.revoker = revoker;
        this.actionTokens = actionTokens;
        this.jwtService = jwtService;
        this.policy = policy;
        this.passwordEncoder = passwordEncoder;
        this.outbox = outbox;
        this.links = links;
        this.audit = audit;
        this.tx = new TransactionTemplate(txManager);
        this.accessTtlSeconds = props.security().jwt().accessTtl().toSeconds();
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    public CustomerLoginResponse register(
            long companyId, CustomerRegisterRequest req, String locale, Optional<UUID> guestId, ClientInfo client) {
        companies.requireOpenToCustomers(companyId);
        if (req.phone() == null && req.email() == null) {
            throw new InvalidFieldsException(List.of(
                    new InvalidField("phone", "ContactRequired", "validation.customer.contactRequired"),
                    new InvalidField("email", "ContactRequired", "validation.customer.contactRequired")));
        }
        policy.validate(req.password(), req.email());
        String hash = passwordEncoder.encode(req.password());
        return tx.execute(status -> newSession(
                customers.register(req.phone(), req.email(), hash, req.displayName(), locale, guestId), client));
    }

    // Not @Transactional: bcrypt must not hold a DB connection.
    public CustomerLoginResponse login(long companyId, String identifier, String password, ClientInfo client) {
        String lockKey = lockKey(companyId, identifier);
        attempts.checkNotLocked(lockKey, client.ip());
        companies.requireOpenToCustomers(companyId);
        CustomerAccount account = customers.findByIdentifier(identifier).orElse(null);
        boolean matches = passwordEncoder.matches(password, account == null ? dummyHash : account.passwordHash());
        if (account == null || !matches) {
            attempts.recordFailure(lockKey, client.ip());
            audit.recordAs(
                    null,
                    AuditAction.LOGIN_FAILED,
                    companyId,
                    "CUSTOMER",
                    account == null ? null : account.id(),
                    Map.of("reason", ErrorCode.INVALID_CREDENTIALS.name()));
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        if (!account.active()) {
            throw new BusinessException(ErrorCode.ACCOUNT_DISABLED);
        }
        attempts.reset(lockKey);
        return tx.execute(status -> {
            customers.touchLastLogin(account.id());
            audit.recordAs(
                    CustomerPrincipalLoader.principalOf(account),
                    AuditAction.LOGIN_SUCCESS,
                    companyId,
                    "CUSTOMER",
                    account.id(),
                    null);
            return newSession(account, client);
        });
    }

    public CustomerLoginResponse refresh(String rawToken, ClientInfo client) {
        RefreshTokenService.Rotation rotation =
                refreshTokens.rotate(rawToken, PrincipalType.CUSTOMER, client.ip(), client.userAgent());
        CustomerAccount account = customers
                .findById(rotation.principal().id())
                .orElseThrow(() -> new BusinessException(ErrorCode.ACCOUNT_DISABLED));
        return new CustomerLoginResponse(
                jwtService.issueAccess(rotation.principal()), accessTtlSeconds, toMe(account), rotation.newRawToken());
    }

    public void logout(String rawToken, CurrentPrincipal principal) {
        tx.executeWithoutResult(status -> {
            if (rawToken != null) {
                refreshTokens.revoke(rawToken, principal);
            }
            audit.recordAs(principal, AuditAction.LOGOUT, principal.companyId(), "CUSTOMER", principal.id(), null);
        });
    }

    // Always the same answer. Phone-only members ask the shop to reset instead (BR-U6).
    public void forgot(long companyId, String email) {
        CompanySummaryDto shop;
        try {
            shop = companies.requireOpenToCustomers(companyId);
        } catch (BusinessException e) {
            return;
        }
        tx.executeWithoutResult(status -> customers
                .findByEmail(email)
                .filter(CustomerAccount::active)
                .ifPresent(account -> {
                    String token =
                            actionTokens.create(PrincipalType.CUSTOMER, account.id(), ActionPurpose.RESET_PASSWORD);
                    outbox.enqueue(
                            companyId,
                            EmailTemplate.RESET_PASSWORD,
                            account.email(),
                            account.locale(),
                            Map.of(
                                    "name", account.displayName(),
                                    "shopName", shop.name(),
                                    "link", links.resetCustomerPassword(shop.slug(), token)));
                }));
    }

    // A token from another shop is not found in this shop's tenant and the whole step rolls back.
    public void reset(long companyId, String token, String newPassword) {
        CustomerAccount account = tx.execute(status -> {
            ActionTokenClaim claim = actionTokens.consume(token, ActionPurpose.RESET_PASSWORD);
            CustomerAccount found = customers
                    .findById(claim.principalId())
                    .filter(a -> claim.type() == PrincipalType.CUSTOMER && a.active() && a.companyId() == companyId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.ACTION_TOKEN_INVALID));
            policy.validate(newPassword, found.email());
            customers.changePassword(found.id(), passwordEncoder.encode(newPassword));
            audit.recordAs(
                    CustomerPrincipalLoader.principalOf(found),
                    AuditAction.PASSWORD_RESET,
                    companyId,
                    "CUSTOMER",
                    found.id(),
                    null);
            revoker.revokeAll(PrincipalType.CUSTOMER, found.id());
            return found;
        });
        lockKeys(account).forEach(attempts::reset);
    }

    // Keeps the sessions: the phone is only a name to log in with.
    public CustomerMeDto changePhone(CurrentPrincipal principal, String phone, String password, ClientInfo client) {
        CustomerAccount account = requirePassword(principal, password, client);
        if (!phone.equals(account.phone())) {
            tx.executeWithoutResult(status -> {
                customers.changePhone(account.id(), account.passwordHash(), phone);
                audit.recordAs(
                        principal,
                        AuditAction.CUSTOMER_PHONE_CHANGED,
                        account.companyId(),
                        "CUSTOMER",
                        account.id(),
                        null);
            });
        }
        return me(principal);
    }

    public CustomerLoginResponse changePassword(
            CurrentPrincipal principal, String current, String next, ClientInfo client) {
        CustomerAccount account = requirePassword(principal, current, client);
        policy.validate(next, account.email());
        String hash = passwordEncoder.encode(next);
        return tx.execute(status -> {
            customers.replacePassword(account.id(), account.passwordHash(), hash);
            audit.recordAs(
                    principal, AuditAction.PASSWORD_CHANGED, account.companyId(), "CUSTOMER", account.id(), null);
            int version = revoker.revokeAll(PrincipalType.CUSTOMER, account.id());
            CurrentPrincipal renewed = new CurrentPrincipal(
                    principal.type(), principal.id(), principal.role(), principal.companyId(), version);
            return newSession(account, renewed, client);
        });
    }

    // Wrong passwords count towards the login lock, so a stolen session cannot guess forever.
    private CustomerAccount requirePassword(CurrentPrincipal principal, String password, ClientInfo client) {
        CustomerAccount account =
                customers.findById(principal.id()).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        List<String> keys = lockKeys(account);
        keys.forEach(key -> attempts.checkNotLocked(key, client.ip()));
        if (!passwordEncoder.matches(password, account.passwordHash())) {
            // One key only: each call also counts once for the address.
            attempts.recordFailure(keys.getFirst(), client.ip());
            throw new BusinessException(ErrorCode.CURRENT_PASSWORD_WRONG);
        }
        keys.forEach(attempts::reset);
        return account;
    }

    public CustomerMeDto me(CurrentPrincipal principal) {
        return toMe(customers.findById(principal.id()).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND)));
    }

    public CustomerMeDto updateMe(CurrentPrincipal principal, String displayName, String locale) {
        return toMe(customers.updateProfile(principal.id(), displayName, locale));
    }

    private CustomerLoginResponse newSession(CustomerAccount account, ClientInfo client) {
        return newSession(account, CustomerPrincipalLoader.principalOf(account), client);
    }

    private CustomerLoginResponse newSession(CustomerAccount account, CurrentPrincipal principal, ClientInfo client) {
        String refresh = refreshTokens.issue(principal, client.ip(), client.userAgent());
        return new CustomerLoginResponse(jwtService.issueAccess(principal), accessTtlSeconds, toMe(account), refresh);
    }

    // A member can log in with either, and each has its own count.
    private static List<String> lockKeys(CustomerAccount account) {
        return Stream.of(account.phone(), account.email())
                .filter(Objects::nonNull)
                .map(identifier -> lockKey(account.companyId(), identifier))
                .toList();
    }

    // Separate from staff lockout keys: one phone may be a member of several shops.
    private static String lockKey(long companyId, String identifier) {
        return "c:" + companyId + ":" + identifier.strip().toLowerCase(Locale.ROOT);
    }

    private static CustomerMeDto toMe(CustomerAccount a) {
        return new CustomerMeDto(a.id(), a.displayName(), a.phone(), a.email(), a.locale(), a.pointsBalance());
    }
}
