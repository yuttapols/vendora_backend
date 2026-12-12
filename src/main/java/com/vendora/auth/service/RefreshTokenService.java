package com.vendora.auth.service;

import com.vendora.auth.entity.RefreshToken;
import com.vendora.auth.repository.RefreshTokenRepository;
import com.vendora.common.config.VendoraProperties;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.security.TokenHasher;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RefreshTokenService {

    private final RefreshTokenRepository tokens;
    private final VendoraProperties.Jwt jwt;
    private final Clock clock;

    public RefreshTokenService(RefreshTokenRepository tokens, VendoraProperties props, Clock clock) {
        this.tokens = tokens;
        this.jwt = props.security().jwt();
        this.clock = clock;
    }

    // familyId null starts a new family (a new login).
    @Transactional
    public String issue(PrincipalType type, long principalId, UUID familyId, String ip, String userAgent) {
        String raw = TokenHasher.newOpaqueToken();
        Instant now = clock.instant();
        tokens.save(new RefreshToken(
                type,
                principalId,
                familyId == null ? UUID.randomUUID() : familyId,
                TokenHasher.sha256Hex(raw),
                now,
                now.plus(ttl(type)),
                ip == null ? null : InetAddress.ofLiteral(ip),
                userAgent));
        return raw;
    }

    public Duration ttl(PrincipalType type) {
        return type == PrincipalType.STAFF ? jwt.refreshTtlStaff() : jwt.refreshTtlCustomer();
    }
}
