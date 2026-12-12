package com.vendora.catalog.repository;

import com.vendora.catalog.entity.OptionGroup;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

// Scoped to the current shop by @TenantId.
public interface OptionGroupRepository extends JpaRepository<OptionGroup, Long> {

    @Query("select g from OptionGroup g where g.productId = :productId and g.deletedAt is null"
            + " order by g.sortOrder, g.id")
    List<OptionGroup> findLiveByProduct(long productId);
}
