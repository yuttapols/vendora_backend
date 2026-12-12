package com.vendora.staff.repository;

import com.vendora.staff.entity.User;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmailIgnoreCase(String email);

    Optional<User> findByIdAndCompanyId(Long id, Long companyId);

    @Modifying
    @Query("update User u set u.lastLoginAt = :now where u.id = :id")
    void touchLastLogin(Long id, Instant now);

    @Modifying
    @Query("update User u set u.passwordHash = :hash, u.updatedAt = :now where u.id = :id")
    void updatePassword(Long id, String hash, Instant now);
}
