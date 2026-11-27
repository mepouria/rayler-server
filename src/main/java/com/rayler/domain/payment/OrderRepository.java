package com.rayler.domain.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {
    Optional<Order> findByIdempotencyKey(String key);
    Optional<Order> findByExternalId(String externalId);
    Optional<Order> findByIdAndAccountId(Long id, Long accountId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") Long id);

    List<Order> findByStatusAndCreatedAtBeforeOrderByCreatedAtAsc(String status, Instant createdAt, Pageable pageable);
    List<Order> findAllByOrderByCreatedAtDesc();
    List<Order> findByAccountIdOrderByCreatedAtDesc(Long accountId);
    Page<Order> findByAccountId(Long accountId, Pageable pageable);
    long countByAccountId(Long accountId);
    long countByAccountIdAndStatus(Long accountId, String status);
    long countByStatus(String status);

    @Query("select o.accountId, count(o), sum(o.totalAmount) from Order o " +
            "where lower(o.status) = 'paid' group by o.accountId order by sum(o.totalAmount) desc")
    List<Object[]> topPayingAccounts(Pageable pageable);

    // Branch-selected admin search: never bind null parameters (PostgreSQL bytea issue).
    @Query("select o from Order o where lower(o.status) = lower(:status) and o.accountId = :accountId")
    Page<Order> searchByStatusAndAccount(@Param("status") String status, @Param("accountId") Long accountId, Pageable pageable);

    @Query("select o from Order o where lower(o.status) = lower(:status)")
    Page<Order> searchByStatus(@Param("status") String status, Pageable pageable);

    @Query("select o from Order o where o.accountId = :accountId")
    Page<Order> searchByAccount(@Param("accountId") Long accountId, Pageable pageable);

    /** Dispatching wrapper — concrete queries only, so null params are never bound. */
    default Page<Order> searchAdminOrders(String status, Long accountId, Pageable pageable) {
        String st = status == null ? "" : status.trim();
        boolean hasStatus = !st.isEmpty(), hasAccount = accountId != null;
        if (hasStatus && hasAccount) return searchByStatusAndAccount(st, accountId, pageable);
        if (hasStatus) return searchByStatus(st, pageable);
        if (hasAccount) return searchByAccount(accountId, pageable);
        return findAll(pageable);
    }
}
