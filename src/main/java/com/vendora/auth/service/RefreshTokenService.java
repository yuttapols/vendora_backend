package com.vendora.auth.service;

import com.vendora.auth.entity.RefreshToken;
import com.vendora.auth.repository.RefreshTokenRepository;
import com.vendora.common.audit.AuditAction;
import com.vendora.common.audit.AuditLogService;
import com.vendora.common.config.VendoraProperties;
import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.security.SessionLock;
import com.vendora.common.security.TokenHasher;
import com.vendora.common.security.TokenVersionCache;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);

    private final RefreshTokenRepository tokens;
    private final TokenVersionCache tokenVersions;
    private final SessionLock lock;
    private final AuditLogService audit;
    private final Map<PrincipalType, PrincipalLoader> loaders;
    private final VendoraProperties.Jwt jwt;
    private final Clock clock;

    public record Rotation(String newRawToken, CurrentPrincipal principal) {}

    public RefreshTokenService(
            RefreshTokenRepository tokens,
            TokenVersionCache tokenVersions,
            SessionLock lock,
            AuditLogService audit,
            List<PrincipalLoader> loaders,
            VendoraProperties props,
            Clock clock) {
        this.tokens = tokens;
        this.tokenVersions = tokenVersions;
        this.lock = lock;
        this.audit = audit;
        this.loaders = loaders.stream().collect(Collectors.toMap(PrincipalLoader::type, Function.identity()));
        this.jwt = props.security().jwt();
        this.clock = clock;
    }

    // Starts a new token family for a new login. Refused when the sessions were revoked after the password check.
    @Transactional
    public String issue(CurrentPrincipal principal, String ip, String userAgent) {
        lock.acquire(principal.type(), principal.id());
        if (!tokenVersions.isLatest(principal)) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        String raw = TokenHasher.newOpaqueToken();
        save(raw, principal.type(), principal.id(), UUID.randomUUID(), ip, userAgent);
        return raw;
    }

    // noRollbackFor: revocations must be committed even though the caller gets an error.
    @Transactional(noRollbackFor = BusinessException.class)
    public Rotation rotate(String rawToken, PrincipalType expected, String ip, String userAgent) {
        String hash = TokenHasher.sha256Hex(rawToken);
        // Lock the account before the token row, in the same order as SessionRevoker.
        tokens.findPrincipalId(hash, expected).ifPresent(id -> lock.acquire(expected, id));
        // Read after the wait: SessionRevoker skips tokens that expired meanwhile, so they must be refused here.
        Instant now = clock.instant();
        RefreshToken token = tokens.findByTokenHash(hash)
                .filter(t -> t.getPrincipalType() == expected)
                .orElseThrow(() -> new BadCredentialsException("Unknown refresh token"));
        if (token.getRevokedAt() != null) {
            throw rejectRevoked(token, now);
        }
        if (!now.isBefore(token.getExpiresAt())) {
            throw new BusinessException(ErrorCode.TOKEN_EXPIRED);
        }
        CurrentPrincipal principal;
        try {
            principal = loaders.get(expected).loadActive(token.getPrincipalId());
        } catch (BusinessException e) {
            token.revoke(now);
            throw e;
        }
        String raw = TokenHasher.newOpaqueToken();
        RefreshToken next = save(raw, expected, token.getPrincipalId(), token.getFamilyId(), ip, userAgent);
        token.replaceWith(next, now);
        return new Rotation(raw, principal);
    }

    // Ends the whole family: the token may already have been rotated by another tab.
    @Transactional
    public void revoke(String rawToken, CurrentPrincipal owner) {
        lock.acquire(owner.type(), owner.id());
        tokens.findByTokenHash(TokenHasher.sha256Hex(rawToken))
                .filter(t -> t.getPrincipalType() == owner.type() && t.getPrincipalId() == owner.id())
                .ifPresent(t -> tokens.revokeFamily(t.getFamilyId(), clock.instant()));
    }

    public Duration ttl(PrincipalType type) {
        return type == PrincipalType.STAFF ? jwt.refreshTtlStaff() : jwt.refreshTtlCustomer();
    }

    // Rotated token used again = likely stolen. Only the first replay kills the sessions;
    // later replays must not let the holder log the user out again and again.
    private RuntimeException rejectRevoked(RefreshToken token, Instant now) {
        if (token.getReplacedById() == null) {
            return new BadCredentialsException("Refresh token was revoked");
        }
        if (tokens.revokeFamily(token.getFamilyId(), now) > 0) {
            tokenVersions.bump(token.getPrincipalType(), token.getPrincipalId());
            audit.record(
                    AuditAction.REFRESH_REUSED,
                    null,
                    token.getPrincipalType() == PrincipalType.STAFF ? "USER" : "CUSTOMER",
                    token.getPrincipalId(),
                    null);
            log.warn("Refresh token reuse for {}:{}", token.getPrincipalType(), token.getPrincipalId());
        }
        return new BusinessException(ErrorCode.REFRESH_REUSED);
    }

    private RefreshToken save(
            String raw, PrincipalType type, long principalId, UUID familyId, String ip, String userAgent) {
        Instant now = clock.instant();
        return tokens.save(new RefreshToken(
                type,
                principalId,
                familyId,
                TokenHasher.sha256Hex(raw),
                now,
                now.plus(ttl(type)),
                ip == null ? null : InetAddress.ofLiteral(ip),
                userAgent));
    }
}
