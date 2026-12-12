package com.vendora.company.repository;

import com.vendora.common.tenant.CompanyStatus;
import com.vendora.company.entity.Company;
import com.vendora.company.entity.ShopType;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface CompanyRepository extends JpaRepository<Company, Long> {

    // Compared as citext so the unique index is used.
    @Query("select count(c) > 0 from Company c where c.slug = function('citext', :slug)")
    boolean existsBySlug(String slug);

    // Publishing and switching payment methods off must not run at the same time (BR-C7).
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Company> findWithLockById(Long id);

    @Modifying
    @Query("update Company c set c.status = :to, c.updatedAt = :now where c.id = :id and c.status = :from")
    int changeStatus(Long id, CompanyStatus from, CompanyStatus to, Instant now);

    // shop_type is not updatable through the entity on purpose (BR-C3).
    @Modifying
    @Query("update Company c set c.shopType = :shopType, c.updatedAt = :now where c.id = :id")
    void changeShopType(Long id, ShopType shopType, Instant now);

    // BR-C10: cash only, open every day 10:00-20:00.
    @Modifying
    @Query(value = "INSERT INTO company_payment_settings (company_id) VALUES (:companyId)", nativeQuery = true)
    void insertDefaultPaymentSettings(Long companyId);

    @Modifying
    @Query(value = """
            INSERT INTO business_hours (company_id, day_of_week, open_time, close_time)
            SELECT :companyId, d, TIME '10:00', TIME '20:00' FROM generate_series(1, 7) AS d
            """, nativeQuery = true)
    void insertDefaultBusinessHours(Long companyId);
}
