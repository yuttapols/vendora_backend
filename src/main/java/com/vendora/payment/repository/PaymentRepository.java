package com.vendora.payment.repository;

import com.vendora.payment.entity.Payment;
import com.vendora.payment.model.PaymentStatus;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

// Scoped to the current shop by @TenantId. A payment is always looked up together with its bill: the id alone
// would let the holder of one bill link reach the payment of another bill of the shop.
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByIdAndBillId(Long id, long billId);

    // Back office, step 1 of a change: the bill id without loading the payment (it is loaded under lock later).
    @Query("select p.billId from Payment p where p.id = :id")
    Optional<Long> findBillIdById(Long id);

    // Back office, step 3: only after BillAccess.lock(billId) in the same transaction (design ITER4 §3.1).
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id and p.billId = :billId")
    Optional<Payment> lockByIdAndBillId(Long id, long billId);

    Optional<Payment> findFirstByBillIdOrderByIdDesc(long billId);

    // At most one: uq_payments_active_per_bill.
    Optional<Payment> findByBillIdAndStatus(long billId, PaymentStatus status);

    Optional<Payment> findByIdempotencyKey(UUID idempotencyKey);
}
