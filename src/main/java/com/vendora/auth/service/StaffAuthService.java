package com.vendora.auth.service;

import com.vendora.auth.dto.LoginResponse;
import com.vendora.auth.dto.MeResponse;
import com.vendora.auth.dto.StaffUserDto;
import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.config.VendoraProperties;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.JwtService;
import com.vendora.common.security.Masking;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.tenant.CompanyStatusCache;
import com.vendora.common.web.ClientIpResolver.ClientInfo;
import com.vendora.company.dto.CompanyAccessDto;
import com.vendora.company.entity.CompanyStatus;
import com.vendora.company.service.CompanyQueryService;
import com.vendora.staff.entity.User;
import com.vendora.staff.entity.UserRole;
import com.vendora.staff.entity.UserStatus;
import com.vendora.staff.repository.UserRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class StaffAuthService {

    private final UserRepository users;
    private final CompanyQueryService companies;
    private final CompanyStatusCache companyStatus;
    private final LoginAttemptService attempts;
    private final RefreshTokenService refreshTokens;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService audit;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final long accessTtlSeconds;
    private final String dummyHash;

    public StaffAuthService(
            UserRepository users,
            CompanyQueryService companies,
            CompanyStatusCache companyStatus,
            LoginAttemptService attempts,
            RefreshTokenService refreshTokens,
            JwtService jwtService,
            PasswordEncoder passwordEncoder,
            AuditLogService audit,
            Clock clock,
            PlatformTransactionManager txManager,
            VendoraProperties props) {
        this.users = users;
        this.companies = companies;
        this.companyStatus = companyStatus;
        this.attempts = attempts;
        this.refreshTokens = refreshTokens;
        this.jwtService = jwtService;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        this.accessTtlSeconds = props.security().jwt().accessTtl().toSeconds();
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    // Not @Transactional: bcrypt must not hold a DB connection, and failure audits must be kept.
    public LoginResponse login(String email, String password, ClientInfo client) {
        String emailLower = email.toLowerCase(Locale.ROOT);
        attempts.checkNotLocked(emailLower, client.ip());
        User user = users.findByEmailIgnoreCase(emailLower).orElse(null);
        boolean canLogin = user != null && user.getPasswordHash() != null && user.getStatus() != UserStatus.INVITED;
        boolean matches = passwordEncoder.matches(password, canLogin ? user.getPasswordHash() : dummyHash);
        if (!canLogin || !matches) {
            attempts.recordFailure(emailLower, client.ip());
            throw denied(ErrorCode.INVALID_CREDENTIALS, user, emailLower);
        }
        ErrorCode blocked = blockedReason(user);
        if (blocked != null) {
            throw denied(blocked, user, emailLower);
        }
        attempts.reset(emailLower);
        CurrentPrincipal principal = principalOf(user);
        String refresh = tx.execute(status -> {
            users.touchLastLogin(user.getId(), clock.instant());
            audit.recordAs(principal, AuditAction.LOGIN_SUCCESS, user.getCompanyId(), "USER", user.getId(), null);
            return refreshTokens.issue(PrincipalType.STAFF, user.getId(), null, client.ip(), client.userAgent());
        });
        return new LoginResponse(jwtService.issueAccess(principal), accessTtlSeconds, toDto(user), refresh);
    }

    public MeResponse me(CurrentPrincipal principal) {
        User user = users.findById(principal.id()).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (user.getCompanyId() == null) {
            return new MeResponse(toDto(user), null, List.of(), List.of("CONSOLE"));
        }
        CompanyAccessDto access = companies.access(user.getCompanyId());
        return new MeResponse(
                toDto(user),
                access.summary(),
                access.capabilities().stream().map(Enum::name).toList(),
                permissions(user.getRole(), access));
    }

    private ErrorCode blockedReason(User user) {
        if (user.getStatus() == UserStatus.DISABLED) {
            return ErrorCode.ACCOUNT_DISABLED;
        }
        if (user.getCompanyId() == null) {
            return null;
        }
        if (user.getRole() == UserRole.ADMIN_COMPANY && user.getEmailVerifiedAt() == null) {
            return ErrorCode.EMAIL_NOT_VERIFIED;
        }
        return companyStatus.status(user.getCompanyId()) == CompanyStatus.SUSPENDED
                ? ErrorCode.COMPANY_SUSPENDED
                : null;
    }

    private BusinessException denied(ErrorCode code, User user, String emailLower) {
        audit.recordAs(
                null,
                AuditAction.LOGIN_FAILED,
                user == null ? null : user.getCompanyId(),
                "USER",
                user == null ? null : user.getId(),
                Map.of("reason", code.name(), "email", Masking.email(emailLower)));
        return new BusinessException(code);
    }

    private static List<String> permissions(UserRole role, CompanyAccessDto access) {
        if (role == UserRole.ADMIN_COMPANY) {
            return List.of("MANAGE_STAFF", "MANAGE_SETTINGS", "ADJUST_STOCK", "VIEW_REPORTS");
        }
        List<String> result = new ArrayList<>();
        if (access.employeeCanAdjustStock()) {
            result.add("ADJUST_STOCK");
        }
        if (access.employeeCanViewReports()) {
            result.add("VIEW_REPORTS");
        }
        return result;
    }

    private static CurrentPrincipal principalOf(User user) {
        return new CurrentPrincipal(
                PrincipalType.STAFF, user.getId(), user.getRole().name(), user.getCompanyId(), user.getTokenVersion());
    }

    private static StaffUserDto toDto(User user) {
        return new StaffUserDto(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getRole().name(),
                user.getLocale());
    }
}
