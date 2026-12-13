package com.vendora.payment.repository;

import com.vendora.payment.entity.Payment;
import com.vendora.payment.model.PaymentStatus;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

// Scoped to the current shop by @TenantId. A payment is always looked up together with its bill: the id alone
// would let the holder of one bill link reach the payment of another bill of the shop.
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByIdAndBillId(Long id, long billId);

    Optional<Payment> findFirstByBillIdOrderByIdDesc(long billId);

    // At most one: uq_payments_active_per_bill.
    Optional<Payment> findByBillIdAndStatus(long billId, PaymentStatus status);

    Optional<Payment> findByIdempotencyKey(UUID idempotencyKey);
}
