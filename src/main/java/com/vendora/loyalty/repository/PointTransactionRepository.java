package com.vendora.loyalty.repository;

import com.vendora.loyalty.entity.PointTransaction;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

// Scoped to the current shop by @TenantId. Insert only: the table refuses UPDATE and DELETE (V20).
public interface PointTransactionRepository extends JpaRepository<PointTransaction, Long> {

    // At most one (uq_points_earn_per_payment).
    @Query("select t from PointTransaction t where t.paymentId = :paymentId"
            + " and t.type = com.vendora.loyalty.model.PointType.EARN")
    Optional<PointTransaction> findEarnOfPayment(Long paymentId);
}
