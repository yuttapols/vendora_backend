package com.vendora.catalog.repository;

import com.vendora.catalog.entity.Category;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

// Scoped to the current shop by @TenantId.
public interface CategoryRepository extends JpaRepository<Category, Long> {

    @Query("select c from Category c where c.id = :id and c.deletedAt is null")
    Optional<Category> findLive(Long id);

    // Delete locks the row before counting products, so a product created at the same time cannot slip in
    // (the trigger trg_products_category_live closes the other direction, schema.md §2.3).
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Category c where c.id = :id and c.deletedAt is null")
    Optional<Category> lockLive(Long id);
}
