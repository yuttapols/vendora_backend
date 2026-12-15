package com.vendora.receipt.repository;

import com.vendora.receipt.entity.Receipt;
import org.springframework.data.jpa.repository.JpaRepository;

// Scoped to the current shop by @TenantId. Insert only: changes go through ReceiptQueries, and there is no delete
// (V18 revokes it).
public interface ReceiptRepository extends JpaRepository<Receipt, Long> {}
