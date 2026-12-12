package com.vendora.catalog.repository;

import com.vendora.catalog.entity.ProductOption;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

// Scoped to the current shop by @TenantId.
public interface ProductOptionRepository extends JpaRepository<ProductOption, Long> {

    @Query("select o from ProductOption o where o.optionGroupId in :groupIds and o.deletedAt is null"
            + " order by o.sortOrder, o.id")
    List<ProductOption> findLiveByGroups(Collection<Long> groupIds);
}
