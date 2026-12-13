package com.vendora.ordering.repository;

import com.vendora.ordering.entity.Bill;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

// Scoped to the current shop by @TenantId. Never load a Bill and lock it afterwards in the same transaction:
// Hibernate would keep the state it read first. Look up the id, then lock.
public interface BillRepository extends JpaRepository<Bill, Long> {

    @Query("select b.id from Bill b where b.publicToken = :publicToken")
    Optional<Long> findIdByPublicToken(String publicToken);

    // A query, unlike findById, always has the shop in its WHERE.
    @Query("select b from Bill b where b.id = :id")
    Optional<Bill> findRow(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Bill b where b.id = :id")
    Optional<Bill> lock(Long id);

    // Only after the lock on the table, so no second bill can be opened meanwhile.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Bill b where b.tableId = :tableId and b.status = com.vendora.ordering.model.BillStatus.OPEN")
    Optional<Bill> lockOpenOfTable(Long tableId);

    @Query("select b from Bill b where b.tableId = :tableId and b.status = com.vendora.ordering.model.BillStatus.OPEN")
    Optional<Bill> findOpenOfTable(Long tableId);

    // Without loading the other bill: a void of a payment may not reopen a bill while the table has a new one.
    @Query("select count(b) > 0 from Bill b where b.tableId = :tableId and b.id <> :billId"
            + " and b.status = com.vendora.ordering.model.BillStatus.OPEN")
    boolean existsOtherOpenOfTable(Long tableId, Long billId);
}
