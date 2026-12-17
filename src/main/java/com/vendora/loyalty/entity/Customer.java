package com.vendora.loyalty.entity;

import com.vendora.common.persistence.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "customers")
public class Customer extends TenantScopedEntity {

    public enum Status {
        ACTIVE,
        DISABLED
    }

    @Column(length = 10)
    private String phone;

    @Column(columnDefinition = "citext")
    private String email;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "display_name", nullable = false, length = 60)
    private String displayName;

    @Column(nullable = false, length = 5)
    private String locale;

    // Changed only with SQL through PointsQueries (design ITER6 §4): a full-row UPDATE of a stale entity would
    // otherwise write back an old balance.
    @Column(name = "points_balance", nullable = false, updatable = false)
    private int pointsBalance;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    // Changed only through TokenVersionCache.bump.
    @Column(name = "token_version", nullable = false, updatable = false)
    private int tokenVersion;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    protected Customer() {}

    public static Customer register(
            String phone, String email, String passwordHash, String displayName, String locale) {
        Customer c = new Customer();
        c.phone = phone;
        c.email = email;
        c.passwordHash = passwordHash;
        c.displayName = displayName;
        c.locale = locale;
        return c;
    }

    public void changeProfile(String displayName, String locale) {
        this.displayName = displayName;
        this.locale = locale;
    }

    public String getPhone() {
        return phone;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getLocale() {
        return locale;
    }

    public int getPointsBalance() {
        return pointsBalance;
    }

    public Status getStatus() {
        return status;
    }

    public int getTokenVersion() {
        return tokenVersion;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }
}
