package com.vendora.auth.entity;

import com.vendora.common.security.PrincipalType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.net.InetAddress;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

// Only the SHA-256 of the token is stored.
@Entity
@Table(name = "refresh_tokens")
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "principal_type", nullable = false, length = 10, updatable = false)
    private PrincipalType principalType;

    @Column(name = "principal_id", nullable = false, updatable = false)
    private long principalId;

    @Column(name = "family_id", nullable = false, updatable = false)
    private UUID familyId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "token_hash", nullable = false, length = 64, updatable = false)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "replaced_by_id")
    private Long replacedById;

    @Column(name = "created_ip", updatable = false)
    private InetAddress createdIp;

    @Column(name = "user_agent", length = 300, updatable = false)
    private String userAgent;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected RefreshToken() {}

    public RefreshToken(
            PrincipalType principalType,
            long principalId,
            UUID familyId,
            String tokenHash,
            Instant createdAt,
            Instant expiresAt,
            InetAddress createdIp,
            String userAgent) {
        this.principalType = principalType;
        this.principalId = principalId;
        this.familyId = familyId;
        this.tokenHash = tokenHash;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.createdIp = createdIp;
        this.userAgent = userAgent;
    }

    public void revoke(Instant now) {
        revokedAt = now;
    }

    public void replaceWith(RefreshToken next, Instant now) {
        revokedAt = now;
        replacedById = next.id;
    }

    public Long getId() {
        return id;
    }

    public PrincipalType getPrincipalType() {
        return principalType;
    }

    public long getPrincipalId() {
        return principalId;
    }

    public UUID getFamilyId() {
        return familyId;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public Long getReplacedById() {
        return replacedById;
    }
}
