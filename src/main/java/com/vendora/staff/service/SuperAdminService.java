package com.vendora.staff.service;

import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.error.InvalidFieldsException;
import com.vendora.common.error.InvalidFieldsException.InvalidField;
import com.vendora.common.i18n.SupportedLocales;
import com.vendora.common.notification.EmailLinks;
import com.vendora.common.notification.EmailTemplate;
import com.vendora.common.notification.OutboxService;
import com.vendora.common.security.ActionPurpose;
import com.vendora.common.security.ActionTokenService;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.security.SessionRevoker;
import com.vendora.staff.dto.CreateSuperAdminRequest;
import com.vendora.staff.dto.StaffDto;
import com.vendora.staff.entity.User;
import com.vendora.staff.mapper.StaffMapper;
import com.vendora.staff.model.UserRole;
import com.vendora.staff.model.UserStatus;
import com.vendora.staff.repository.UserRepository;
import java.util.List;
import java.util.Map;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Vendora's own team (no company).
@Service
@Transactional
public class SuperAdminService {

    private final UserRepository users;
    private final StaffMapper mapper;
    private final ActionTokenService actionTokens;
    private final SessionRevoker revoker;
    private final OutboxService outbox;
    private final EmailLinks links;
    private final AuditLogService audit;

    public SuperAdminService(
            UserRepository users,
            StaffMapper mapper,
            ActionTokenService actionTokens,
            SessionRevoker revoker,
            OutboxService outbox,
            EmailLinks links,
            AuditLogService audit) {
        this.users = users;
        this.mapper = mapper;
        this.actionTokens = actionTokens;
        this.revoker = revoker;
        this.outbox = outbox;
        this.links = links;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<StaffDto> list() {
        return users.findByRoleOrderById(UserRole.SUPER_ADMIN).stream()
                .map(mapper::toDto)
                .toList();
    }

    public StaffDto invite(CreateSuperAdminRequest req) {
        if (users.existsByEmailIgnoreCase(req.email())) {
            throw new BusinessException(ErrorCode.EMAIL_TAKEN);
        }
        String locale =
                SupportedLocales.normalize(LocaleContextHolder.getLocale()).getLanguage();
        User user = users.saveAndFlush(User.inviteSuperAdmin(req.email(), req.fullName(), locale));
        String token = actionTokens.create(PrincipalType.STAFF, user.getId(), ActionPurpose.INVITE);
        outbox.enqueue(
                null,
                EmailTemplate.INVITE,
                user.getEmail(),
                locale,
                Map.of("name", user.getFullName(), "link", links.acceptInvite(token)));
        audit.record(
                AuditAction.STAFF_INVITED, null, "USER", user.getId(), Map.of("role", UserRole.SUPER_ADMIN.name()));
        return mapper.toDto(user);
    }

    // Disabling yourself is refused so the team cannot lock itself out by mistake.
    public StaffDto changeStatus(long actorId, long userId, String status) {
        if (actorId == userId) {
            throw new InvalidFieldsException(List.of(new InvalidField("status", "Self", "validation.oneOf")));
        }
        User user = users.findById(userId)
                .filter(u -> u.getRole() == UserRole.SUPER_ADMIN)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        UserStatus next = UserStatus.valueOf(status);
        if (next == user.getStatus()) {
            return mapper.toDto(user);
        }
        if (next == UserStatus.ACTIVE && user.getPasswordHash() == null) {
            throw new InvalidFieldsException(List.of(new InvalidField("status", "Pattern", "validation.oneOf")));
        }
        user.changeStatus(next);
        users.flush();
        revoker.revokeAll(PrincipalType.STAFF, user.getId());
        audit.record(AuditAction.STAFF_UPDATED, null, "USER", user.getId(), Map.of("status", next.name()));
        return mapper.toDto(user);
    }
}
