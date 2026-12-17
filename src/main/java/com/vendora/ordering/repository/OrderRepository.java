package com.vendora.ordering.repository;

import com.vendora.ordering.entity.Order;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

// Scoped to the current shop by @TenantId. To change an order: find the bill id, lock the bill, lock the order.
public interface OrderRepository extends JpaRepository<Order, Long> {

    interface Ref {
        Long getId();

        Long getBillId();
    }

    Optional<Order> findByPublicToken(String publicToken);

    Optional<Order> findByIdempotencyKey(UUID idempotencyKey);

    // A query, unlike findById, always has the shop in its WHERE.
    @Query("select o from ShopOrder o where o.id = :id")
    Optional<Order> findRow(Long id);

    @Query("select o.id as id, o.billId as billId from ShopOrder o where o.id = :id")
    Optional<Ref> findRef(Long id);

    @Query("select o.id as id, o.billId as billId from ShopOrder o where o.publicToken = :publicToken")
    Optional<Ref> findRefByPublicToken(String publicToken);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from ShopOrder o where o.id = :id")
    Optional<Order> lock(Long id);

    @Query("select o from ShopOrder o where o.billId = :billId order by o.placedAt, o.id")
    List<Order> findByBill(Long billId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from ShopOrder o where o.billId = :billId order by o.id")
    List<Order> lockOfBill(Long billId);

    // Type A: the queue number of the one order of the bill; null for a table bill.
    @Query("select min(o.queueNo) from ShopOrder o where o.billId = :billId")
    String queueNoOfBill(Long billId);

    @Query("select coalesce(max(o.roundNo), 0) from ShopOrder o where o.billId = :billId")
    int lastRound(Long billId);

    @Query("select count(o) from ShopOrder o where o.billId = :billId"
            + " and o.status <> com.vendora.ordering.model.OrderStatus.CANCELLED")
    int countOfBill(Long billId);

    @Query("select coalesce(sum(o.subtotalSatang), 0) from ShopOrder o where o.billId = :billId"
            + " and o.status <> com.vendora.ordering.model.OrderStatus.CANCELLED")
    long sumOfBill(Long billId);
}
