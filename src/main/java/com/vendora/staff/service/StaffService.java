package com.vendora.staff.service;

import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.notification.EmailLinks;
import com.vendora.common.notification.EmailTemplate;
import com.vendora.common.notification.OutboxService;
import com.vendora.common.ratelimit.RateLimitRule;
import com.vendora.common.ratelimit.RateLimitService;
import com.vendora.common.security.ActionPurpose;
import com.vendora.common.security.ActionTokenService;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.security.SessionRevoker;
import com.vendora.common.tenant.ShopDirectory;
import com.vendora.common.tenant.ShopDirectory.ShopBasics;
import com.vendora.staff.dto.InviteStaffRequest;
import com.vendora.staff.dto.PatchStaffRequest;
import com.vendora.staff.dto.StaffDto;
import com.vendora.staff.entity.User;
import com.vendora.staff.mapper.StaffMapper;
import com.vendora.staff.model.UserRole;
import com.vendora.staff.model.UserStatus;
import com.vendora.staff.repository.UserRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class StaffService {

    private final UserRepository users;
    private final UserAccountService accounts;
    private final StaffMapper mapper;
    private final ActionTokenService actionTokens;
    private final SessionRevoker revoker;
    private final ShopDirectory shops;
    private final OutboxService outbox;
    private final EmailLinks links;
    private final AuditLogService audit;
    private final RateLimitService rateLimits;

    public StaffService(
            UserRepository users,
            UserAccountService accounts,
            StaffMapper mapper,
            ActionTokenService actionTokens,
            SessionRevoker revoker,
            ShopDirectory shops,
            OutboxService outbox,
            EmailLinks links,
            AuditLogService audit,
            RateLimitService rateLimits) {
        this.users = users;
        this.accounts = accounts;
        this.mapper = mapper;
        this.actionTokens = actionTokens;
        this.revoker = revoker;
        this.shops = shops;
        this.outbox = outbox;
        this.links = links;
        this.audit = audit;
        this.rateLimits = rateLimits;
    }

    @Transactional(readOnly = true)
    public List<StaffDto> list(long companyId) {
        return accounts.listByCompany(companyId);
    }

    // Emails are unique across all shops (BR-U1).
    public StaffDto invite(long companyId, InviteStaffRequest req) {
        rateLimits.consume(RateLimitRule.INVITE_PER_SHOP, String.valueOf(companyId));
        if (users.existsByEmail(req.email())) {
            throw new BusinessException(ErrorCode.EMAIL_TAKEN);
        }
        // Counted only when an email goes out, so another shop cannot use up this person's quota.
        limitRecipient(req.email());
        ShopBasics shop = shops.basics(companyId);
        User user = users.saveAndFlush(User.invite(
                companyId, req.email(), req.fullName(), UserRole.valueOf(req.role()), shop.defaultLocale()));
        sendInvite(user, shop.name());
        audit.record(AuditAction.STAFF_INVITED, companyId, "USER", user.getId(), Map.of("role", req.role()));
        return mapper.toDto(user);
    }

    public StaffDto inviteOwner(long companyId, String email, String fullName) {
        return invite(companyId, new InviteStaffRequest(email, fullName, UserRole.ADMIN_COMPANY.name()));
    }

    // Console help for an owner locked out of the shop: reset link to the first active admin.
    public void sendOwnerPasswordReset(long companyId) {
        User owner = users.findFirstByCompanyIdAndRoleAndStatusOrderById(
                        companyId, UserRole.ADMIN_COMPANY, UserStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        String token = actionTokens.create(PrincipalType.STAFF, owner.getId(), ActionPurpose.RESET_PASSWORD);
        outbox.enqueue(
                companyId,
                EmailTemplate.RESET_PASSWORD,
                owner.getEmail(),
                owner.getLocale(),
                Map.of(
                        "name", owner.getFullName(),
                        "shopName", shops.basics(companyId).name(),
                        "link", links.resetStaffPassword(token)));
        audit.record(AuditAction.OWNER_RESET_SENT, companyId, "USER", owner.getId(), null);
    }

    public void resendInvite(long companyId, long userId) {
        User user = find(companyId, userId);
        if (user.getStatus() != UserStatus.INVITED) {
            throw new BusinessException(ErrorCode.VALIDATION);
        }
        rateLimits.consume(RateLimitRule.INVITE_PER_SHOP, String.valueOf(companyId));
        limitRecipient(user.getEmail());
        sendInvite(user, shops.basics(companyId).name());
    }

    // A free shop must not be able to send spam through our mail domain.
    private void limitRecipient(String email) {
        rateLimits.consume(RateLimitRule.INVITE_PER_EMAIL, email.toLowerCase(Locale.ROOT));
    }

    // BR-C8 keeps one active admin; BR-U4 ends the sessions of a user whose access shrinks or changes.
    public StaffDto patch(long companyId, long userId, PatchStaffRequest req) {
        List<User> activeAdmins =
                users.lockByCompanyIdAndRoleAndStatus(companyId, UserRole.ADMIN_COMPANY, UserStatus.ACTIVE);
        User user = find(companyId, userId);
        UserRole role = req.role() == null ? user.getRole() : UserRole.valueOf(req.role());
        UserStatus status = req.status() == null ? user.getStatus() : UserStatus.valueOf(req.status());
        if (status == UserStatus.ACTIVE && user.getPasswordHash() == null) {
            throw new InvalidFieldsException(List.of(new InvalidField("status", "Pattern", "validation.oneOf")));
        }
        boolean wasActiveAdmin = activeAdmins.stream().anyMatch(a -> a.getId().equals(user.getId()));
        boolean staysActiveAdmin = role == UserRole.ADMIN_COMPANY && status == UserStatus.ACTIVE;
        if (wasActiveAdmin && !staysActiveAdmin && activeAdmins.size() <= 1) {
            throw new BusinessException(ErrorCode.LAST_ADMIN);
        }
        Map<String, Object> changed = new LinkedHashMap<>();
        if (role != user.getRole()) {
            user.changeRole(role);
            changed.put("role", role.name());
        }
        if (status != user.getStatus()) {
            user.changeStatus(status);
            changed.put("status", status.name());
        }
        if (changed.isEmpty()) {
            return mapper.toDto(user);
        }
        users.flush();
        if (changed.containsKey("role") || status == UserStatus.DISABLED) {
            revoker.revokeAll(PrincipalType.STAFF, user.getId());
        }
        audit.record(AuditAction.STAFF_UPDATED, companyId, "USER", user.getId(), changed);
        return mapper.toDto(user);
    }

    private void sendInvite(User user, String shopName) {
        String token = actionTokens.create(PrincipalType.STAFF, user.getId(), ActionPurpose.INVITE);
        outbox.enqueue(
                user.getCompanyId(),
                EmailTemplate.INVITE,
                user.getEmail(),
                user.getLocale(),
                Map.of("name", user.getFullName(), "shopName", shopName, "link", links.acceptInvite(token)));
    }

    private User find(long companyId, long userId) {
        return users.findByIdAndCompanyId(userId, companyId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }
}
