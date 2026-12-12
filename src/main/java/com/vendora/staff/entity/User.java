package com.vendora.staff.entity;

import com.vendora.common.persistence.BaseEntity;
import com.vendora.staff.model.UserRole;
import com.vendora.staff.model.UserStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;

// Not @TenantId: SUPER_ADMIN has no company, so queries pass companyId explicitly.
@Entity
@Table(name = "users")
public class User extends BaseEntity {

    @Column(name = "company_id", updatable = false)
    private Long companyId;

    @Column(nullable = false, columnDefinition = "citext")
    private String email;

    @Column(name = "password_hash", length = 100)
    private String passwordHash;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserRole role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserStatus status = UserStatus.INVITED;

    @Column(nullable = false, length = 5)
    private String locale = "th";

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    // Changed only through TokenVersionCache.bump.
    @Column(name = "token_version", nullable = false, updatable = false)
    private int tokenVersion;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    protected User() {}

    // Can sign in only after the email is verified.
    public static User owner(long companyId, String email, String passwordHash, String fullName, String locale) {
        User u = new User();
        u.companyId = companyId;
        u.email = email;
        u.passwordHash = passwordHash;
        u.fullName = fullName;
        u.role = UserRole.ADMIN_COMPANY;
        u.status = UserStatus.ACTIVE;
        u.locale = locale;
        return u;
    }

    // Waits for the invitee to set a password through the emailed link.
    public static User invite(long companyId, String email, String fullName, UserRole role, String locale) {
        User u = new User();
        u.companyId = companyId;
        u.email = email;
        u.fullName = fullName;
        u.role = role;
        u.status = UserStatus.INVITED;
        u.locale = locale;
        return u;
    }

    public static User inviteSuperAdmin(String email, String fullName, String locale) {
        User u = new User();
        u.email = email;
        u.fullName = fullName;
        u.role = UserRole.SUPER_ADMIN;
        u.status = UserStatus.INVITED;
        u.locale = locale;
        return u;
    }

    public void acceptInvite(String fullName, String passwordHash, Instant now) {
        this.fullName = fullName;
        this.passwordHash = passwordHash;
        this.status = UserStatus.ACTIVE;
        this.emailVerifiedAt = now;
    }

    public void changeRole(UserRole role) {
        this.role = role;
    }

    public void changeStatus(UserStatus status) {
        this.status = status;
    }

    public void markEmailVerified(Instant now) {
        emailVerifiedAt = now;
    }

    public Long getCompanyId() {
        return companyId;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getFullName() {
        return fullName;
    }

    public UserRole getRole() {
        return role;
    }

    public UserStatus getStatus() {
        return status;
    }

    public String getLocale() {
        return locale;
    }

    public Instant getEmailVerifiedAt() {
        return emailVerifiedAt;
    }

    public int getTokenVersion() {
        return tokenVersion;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }
}
