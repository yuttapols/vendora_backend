package com.vendora.receipt.repository;

import com.vendora.receipt.entity.Receipt;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

// Scoped to the current shop by @TenantId. Insert only: changes go through ReceiptQueries, and there is no delete
// (V18 revokes it).
public interface ReceiptRepository extends JpaRepository<Receipt, Long> {

    // RC1, RC3: the latest receipt of a bill, voided or not (design ITER5 §4). companyId is in the WHERE as well as
    // the @TenantId filter.
    Optional<Receipt> findFirstByCompanyIdAndBillIdOrderByIdDesc(Long companyId, long billId);
}
