package com.vendora.catalog.repository;

import com.vendora.catalog.entity.Product;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

// Scoped to the current shop by @TenantId.
public interface ProductRepository extends JpaRepository<Product, Long> {

    @Query("select p from Product p where p.id = :id and p.deletedAt is null")
    Optional<Product> findLive(Long id);

    // Row lock: two image uploads for one product take turns instead of failing on the version check.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Product p where p.id = :id and p.deletedAt is null")
    Optional<Product> findLiveForUpdate(Long id);
}
