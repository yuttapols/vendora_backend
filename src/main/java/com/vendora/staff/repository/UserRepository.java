package com.vendora.staff.repository;

import com.vendora.staff.entity.User;
import com.vendora.staff.model.UserRole;
import com.vendora.staff.model.UserStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, Long> {

    // Compared as citext so the unique index is used. IgnoreCase would scan and match look-alike letters.
    @Query("select u from User u where u.email = function('citext', :email)")
    Optional<User> findByEmail(String email);

    Optional<User> findByIdAndCompanyId(Long id, Long companyId);

    List<User> findByCompanyIdOrderById(Long companyId);

    @Query("select count(u) > 0 from User u where u.email = function('citext', :email)")
    boolean existsByEmail(String email);

    List<User> findByRoleOrderById(UserRole role);

    Optional<User> findFirstByCompanyIdAndRoleAndStatusOrderById(Long companyId, UserRole role, UserStatus status);

    // BR-C8: serializes staff changes of one shop. Rows disabled by a request that committed first drop out.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.companyId = :companyId and u.role = :role and u.status = :status")
    List<User> lockByCompanyIdAndRoleAndStatus(Long companyId, UserRole role, UserStatus status);

    @Modifying
    @Query("update User u set u.lastLoginAt = :now where u.id = :id")
    void touchLastLogin(Long id, Instant now);

    @Modifying
    @Query("update User u set u.passwordHash = :hash, u.updatedAt = :now where u.id = :id")
    void updatePassword(Long id, String hash, Instant now);
}
