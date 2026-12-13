package com.vendora.ordering.repository;

import com.vendora.ordering.entity.DiningTable;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

// Scoped to the current shop by @TenantId: a QR token of another shop is not found.
public interface DiningTableRepository extends JpaRepository<DiningTable, Long> {

    @Query("select t from DiningTable t where t.deletedAt is null order by t.sortOrder, t.id")
    List<DiningTable> findLive();

    @Query("select t from DiningTable t where t.id = :id and t.deletedAt is null")
    Optional<DiningTable> findLive(Long id);

    @Query("select t from DiningTable t where t.qrToken = :qrToken and t.deletedAt is null")
    Optional<DiningTable> findLiveByQrToken(String qrToken);

    // Taken before the bill of the table (lock order of design ITER3 §4.1).
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from DiningTable t where t.id = :id and t.deletedAt is null")
    Optional<DiningTable> lockLive(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from DiningTable t where t.qrToken = :qrToken and t.deletedAt is null")
    Optional<DiningTable> lockLiveByQrToken(String qrToken);

    @Query("select t.id from DiningTable t where t.qrToken = :qrToken and t.deletedAt is null")
    Optional<Long> findLiveIdByQrToken(String qrToken);

    @Query("select count(t) from DiningTable t where t.deletedAt is null")
    long countLive();

    // Deleted tables too: an old order must still show the name of its table.
    @Query("select t.name from DiningTable t where t.id = :id")
    Optional<String> findName(Long id);
}
