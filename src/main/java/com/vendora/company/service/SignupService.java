package com.vendora.company.service;

import com.vendora.auth.service.ActionPurpose;
import com.vendora.auth.service.ActionTokenService;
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
import com.vendora.company.dto.SignupRequest;
import com.vendora.company.dto.SignupResponse;
import com.vendora.company.dto.SlugAvailabilityResponse;
import com.vendora.company.entity.Company;
import com.vendora.company.entity.ShopType;
import com.vendora.company.repository.CompanyRepository;
import com.vendora.staff.entity.User;
import com.vendora.staff.entity.UserStatus;
import com.vendora.staff.repository.UserRepository;
import java.util.Locale;
import java.util.Map;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SignupService {

    private final CompanyRepository companies;
    private final UserRepository users;
    private final ActionTokenService actionTokens;
    private final PasswordPolicy policy;
    private final PasswordEncoder passwordEncoder;
    private final OutboxService outbox;
    private final EmailLinks links;
    private final AuditLogService audit;
    private final TransactionTemplate tx;

    public SignupService(
            CompanyRepository companies,
            UserRepository users,
            ActionTokenService actionTokens,
            PasswordPolicy policy,
            PasswordEncoder passwordEncoder,
            OutboxService outbox,
            EmailLinks links,
            AuditLogService audit,
            PlatformTransactionManager txManager) {
        this.companies = companies;
        this.users = users;
        this.actionTokens = actionTokens;
        this.policy = policy;
        this.passwordEncoder = passwordEncoder;
        this.outbox = outbox;
        this.links = links;
        this.audit = audit;
        this.tx = new TransactionTemplate(txManager);
    }

    @Transactional(readOnly = true)
    public SlugAvailabilityResponse availability(String raw) {
        String slug = SlugPolicy.normalize(raw);
        String reason = SlugPolicy.check(slug).orElseGet(() -> companies.existsBySlug(slug) ? "TAKEN" : null);
        return new SlugAvailabilityResponse(reason == null, reason, slug);
    }

    // Duplicate slug or email is caught by the unique constraints (ConstraintErrorMapper).
    public SignupResponse signup(SignupRequest req) {
        if (SlugPolicy.check(req.slug()).isPresent()) {
            throw new BusinessException(ErrorCode.SLUG_RESERVED);
        }
        policy.validate(req.password(), req.email());
        String hash = passwordEncoder.encode(req.password());
        return tx.execute(status -> {
            Company company = companies.saveAndFlush(
                    Company.signUp(req.slug(), req.shopName(), ShopType.valueOf(req.shopType()), req.locale()));
            companies.insertDefaultPaymentSettings(company.getId());
            companies.insertDefaultBusinessHours(company.getId());
            User owner =
                    users.saveAndFlush(User.owner(company.getId(), req.email(), hash, req.fullName(), req.locale()));
            audit.recordAs(
                    new CurrentPrincipal(
                            PrincipalType.STAFF, owner.getId(), owner.getRole().name(), company.getId(), 0),
                    AuditAction.COMPANY_CREATED,
                    company.getId(),
                    "COMPANY",
                    company.getId(),
                    Map.of("slug", company.getSlug()));
            sendVerification(owner, company.getName());
            return new SignupResponse(company.getId(), company.getSlug());
        });
    }

    // Same answer for every email, like forgot-password.
    @Transactional
    public void resendVerification(String email) {
        users.findByEmailIgnoreCase(email.toLowerCase(Locale.ROOT))
                .filter(u -> u.getStatus() == UserStatus.ACTIVE
                        && u.getCompanyId() != null
                        && u.getEmailVerifiedAt() == null)
                .ifPresent(u -> sendVerification(
                        u, companies.findById(u.getCompanyId()).orElseThrow().getName()));
    }

    private void sendVerification(User owner, String shopName) {
        String token = actionTokens.create(PrincipalType.STAFF, owner.getId(), ActionPurpose.VERIFY_EMAIL);
        outbox.enqueue(
                owner.getCompanyId(),
                EmailTemplate.VERIFY_EMAIL,
                owner.getEmail(),
                owner.getLocale(),
                Map.of("name", owner.getFullName(), "shopName", shopName, "link", links.verifyEmail(token)));
    }
}
