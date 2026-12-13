package com.vendora.loyalty.repository;

import com.vendora.loyalty.entity.Customer;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

// Filtered by the current tenant (@TenantId), so every lookup stays inside one shop.
public interface CustomerRepository extends JpaRepository<Customer, Long> {

    Optional<Customer> findByPhone(String phone);

    // Compared as citext so the unique index is used. IgnoreCase would scan and match look-alike letters.
    @Query("select c from Customer c where c.email = function('citext', :email)")
    Optional<Customer> findByEmail(String email);

    boolean existsByPhone(String phone);

    @Query("select count(c) > 0 from Customer c where c.email = function('citext', :email)")
    boolean existsByEmail(String email);

    @Modifying
    @Query("update Customer c set c.lastLoginAt = :now where c.id = :id")
    void touchLastLogin(Long id, Instant now);

    @Modifying
    @Query("update Customer c set c.passwordHash = :hash, c.updatedAt = :now where c.id = :id")
    void updatePassword(Long id, String hash, Instant now);

    // The two below change nothing when the password was replaced after the caller checked it.
    @Modifying
    @Query("update Customer c set c.passwordHash = :hash, c.updatedAt = :now"
            + " where c.id = :id and c.passwordHash = :checkedHash")
    int replacePassword(Long id, String checkedHash, String hash, Instant now);

    @Modifying
    @Query("update Customer c set c.phone = :phone, c.updatedAt = :now"
            + " where c.id = :id and c.passwordHash = :checkedHash")
    int updatePhone(Long id, String checkedHash, String phone, Instant now);
}
