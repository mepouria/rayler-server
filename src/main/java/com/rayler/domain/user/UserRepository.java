package com.rayler.domain.user;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    boolean existsByPhone(String phone);
    boolean existsByUsername(String username);
    boolean existsByEmailIgnoreCase(String email);
    Optional<User> findByPhone(String phone);
    Optional<User> findByExternalId(String externalId);
    Optional<User> findByUsername(String username);
    Optional<User> findByReferralCodeIgnoreCase(String referralCode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.userId = :userId")
    Optional<User> findByIdForUpdate(@Param("userId") Long userId);
    long countByReferredByUserId(Long referredByUserId);
    Optional<User> findByEmailIgnoreCase(String email);
    Optional<User> findByEmailIgnoreCaseOrPhone(String email, String phone);
    long countByStatus(String status);
    List<User> findAllByStatus(String status);
    Optional<User> findFirstByOwnerTrue();
    boolean existsByOwnerTrue();
    List<User> findAllByOwnerTrue();
    Optional<User> findFirstBySuperAdminTrueOrderByCreatedAtAsc();
    Optional<User> findFirstByAdminTrueOrderByCreatedAtAsc();
    Optional<User> findFirstByStatusOrderByCreatedAtAsc(String status);

    // ------------------------------------------------------------------
    // Branch-selected admin search.
    // Never use "(:param is null or ...)" here: PostgreSQL can bind an untyped
    // null parameter as bytea which makes lower(bytea) explode at runtime
    // (this was the root cause of the "حساب کاربری یافت نشد" toast on the
    // admin accounts page). Each concrete query below only binds the
    // parameters it actually uses.
    // ------------------------------------------------------------------

    @Query("""
        select u from User u
        where lower(u.status) = lower(:status)
          and (lower(coalesce(u.username, '')) like concat('%', lower(:q), '%')
            or lower(coalesce(u.displayName, '')) like concat('%', lower(:q), '%')
            or lower(coalesce(u.email, '')) like concat('%', lower(:q), '%')
            or lower(coalesce(u.phone, '')) like concat('%', lower(:q), '%')
            or lower(coalesce(u.externalId, '')) like concat('%', lower(:q), '%')
            or cast(u.userId as string) like concat('%', :q, '%'))
        """)
    Page<User> searchByStatusAndText(@Param("q") String q, @Param("status") String status, Pageable pageable);

    @Query("""
        select u from User u
        where lower(coalesce(u.username, '')) like concat('%', lower(:q), '%')
           or lower(coalesce(u.displayName, '')) like concat('%', lower(:q), '%')
           or lower(coalesce(u.email, '')) like concat('%', lower(:q), '%')
           or lower(coalesce(u.phone, '')) like concat('%', lower(:q), '%')
           or lower(coalesce(u.externalId, '')) like concat('%', lower(:q), '%')
           or cast(u.userId as string) like concat('%', :q, '%')
        """)
    Page<User> searchByText(@Param("q") String q, Pageable pageable);

    @Query("select u from User u where lower(u.status) = lower(:status)")
    Page<User> searchByStatus(@Param("status") String status, Pageable pageable);

    /** Dispatching wrapper: selects a concrete query so no null parameters are ever bound. */
    default Page<User> searchAdminUsers(String q, String status, Pageable pageable) {
        String query = q == null ? "" : q.trim();
        String selectedStatus = status == null ? "" : status.trim();
        if (!query.isEmpty() && !selectedStatus.isEmpty()) return searchByStatusAndText(query, selectedStatus, pageable);
        if (!query.isEmpty()) return searchByText(query, pageable);
        if (!selectedStatus.isEmpty()) return searchByStatus(selectedStatus, pageable);
        return findAll(pageable);
    }
}
