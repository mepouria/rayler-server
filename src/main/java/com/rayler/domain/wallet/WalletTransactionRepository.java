package com.rayler.domain.wallet;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface WalletTransactionRepository extends JpaRepository<WalletTransaction, Long> {

    Optional<WalletTransaction> findByExternalId(String externalId);

    // ------------------------------------------------------------------
    // Branch-selected admin filter (same pattern as UserRepository).
    // Never use "(:param is null or ...)" in JPQL: PostgreSQL may bind the
    // untyped null as bytea and crash at runtime. Each concrete query below
    // only binds the parameters it actually uses; the default dispatcher
    // picks the right one and never binds a null.
    // ------------------------------------------------------------------

    @Query("select t from WalletTransaction t where t.type = :type order by t.createdAt desc, t.id desc")
    Page<WalletTransaction> searchByType(@Param("type") String type, Pageable pageable);

    @Query("select t from WalletTransaction t where t.status = :status order by t.createdAt desc, t.id desc")
    Page<WalletTransaction> searchByStatus(@Param("status") String status, Pageable pageable);

    @Query("select t from WalletTransaction t where t.type = :type and t.status = :status order by t.createdAt desc, t.id desc")
    Page<WalletTransaction> searchByTypeAndStatus(@Param("type") String type, @Param("status") String status, Pageable pageable);

    /** Dispatching wrapper: selects a concrete query so no null parameters are ever bound. */
    default Page<WalletTransaction> adminSearch(String type, String status, Pageable pageable) {
        String safeType = type == null ? "" : type.trim();
        String safeStatus = status == null ? "" : status.trim();
        Pageable stable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        if (!safeType.isEmpty() && !safeStatus.isEmpty()) return searchByTypeAndStatus(safeType, safeStatus, pageable);
        if (!safeType.isEmpty()) return searchByType(safeType, pageable);
        if (!safeStatus.isEmpty()) return searchByStatus(safeStatus, pageable);
        return findAll(stable);
    }

    Page<WalletTransaction> findByUserIdOrderByCreatedAtDescIdDesc(Long userId, Pageable pageable);

    long countByUserId(Long userId);

    @Query("select t from WalletTransaction t where t.userId = :userId order by t.createdAt desc, t.id desc")
    List<WalletTransaction> latestForUser(@Param("userId") Long userId, Pageable pageable);
}
