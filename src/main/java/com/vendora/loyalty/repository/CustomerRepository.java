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

    Optional<Customer> findByEmailIgnoreCase(String email);

    boolean existsByPhone(String phone);

    boolean existsByEmailIgnoreCase(String email);

    @Modifying
    @Query("update Customer c set c.lastLoginAt = :now where c.id = :id")
    void touchLastLogin(Long id, Instant now);

    @Modifying
    @Query("update Customer c set c.passwordHash = :hash, c.updatedAt = :now where c.id = :id")
    void updatePassword(Long id, String hash, Instant now);
}
