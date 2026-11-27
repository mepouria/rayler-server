package com.rayler.domain.license;

import jakarta.persistence.LockModeType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Lock;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public interface LicenseRepository extends JpaRepository<License, Long>, JpaSpecificationExecutor<License> {
    Optional<License> findByLicenseKey(String licenseKey);
    Optional<License> findByLicenseKeyHash(String licenseKeyHash);
    Optional<License> findByExternalId(String externalId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from License l where l.licenseKeyHash = :keyHash")
    Optional<License> findByKeyHashForUpdate(@Param("keyHash") String keyHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from License l where l.licenseKey = :licenseKey")
    Optional<License> findByLicenseKeyForUpdate(@Param("licenseKey") String licenseKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from License l where l.id = :id")
    Optional<License> findByIdForUpdate(@Param("id") Long id);

    List<License> findByOwnerUserIdOrderByCreatedAtDesc(Long ownerUserId);
    List<License> findByProductIdOrderByCreatedAtDesc(Long productId);
    List<License> findByOwnerUserIdAndProductId(Long ownerUserId, Long productId);
    List<License> findByOwnerUserIdAndStatus(Long ownerUserId, String status);
    List<License> findByStatusAndExpiresAtBetween(String status, java.time.Instant from, java.time.Instant to);
    List<License> findByProductId(Long productId);
    long countByOwnerUserId(Long ownerUserId);
    long countByOwnerUserIdAndStatus(Long ownerUserId, String status);
    long countByProductId(Long productId);
    long countByStatus(String status);
    long countByPlanId(Long planId);

    /**
     * Specification-based admin search. Every predicate is added only when its
     * value is present, so no null parameters are ever bound to SQL. This avoids
     * the PostgreSQL "untyped null inferred as bytea" runtime failure that the
     * old "(:param is null or ...)" JPQL pattern suffered from.
     */
    default Page<License> searchAdminFiltered(Long productId, Long ownerId, String status, String source,
                                              String query, Pageable pageable) {
        final String q = query == null ? "" : query.trim().toLowerCase();
        final String st = status == null ? "" : status.trim().toLowerCase();
        final String src = source == null ? "" : source.trim().toLowerCase();
        return findAll((root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (productId != null) predicates.add(cb.equal(root.get("productId"), productId));
            if (ownerId != null) predicates.add(cb.equal(root.get("ownerUserId"), ownerId));
            if (!st.isEmpty()) predicates.add(cb.equal(cb.lower(root.get("status")), st));
            if (!src.isEmpty()) predicates.add(cb.equal(cb.lower(root.get("source")), src));
            if (!q.isEmpty()) {
                String like = "%" + q + "%";
                List<Predicate> textParts = new ArrayList<>();
                textParts.add(cb.like(cb.lower(cb.coalesce(root.get("note"), "")), like));
                textParts.add(cb.like(cb.lower(cb.coalesce(root.get("keyPrefix"), "")), like));
                textParts.add(cb.like(cb.lower(cb.coalesce(root.get("licenseKey"), "")), like));
                textParts.add(cb.like(cb.lower(cb.coalesce(root.get("previousKeys"), "")), like));
                textParts.add(cb.like(cb.lower(cb.coalesce(root.get("externalId"), "")), like));

                Subquery<Long> ownerSub = cq.subquery(Long.class);
                var userRoot = ownerSub.from(com.rayler.domain.user.User.class);
                List<Predicate> userParts = new ArrayList<>();
                userParts.add(cb.like(cb.lower(cb.coalesce(userRoot.get("username"), "")), like));
                userParts.add(cb.like(cb.lower(cb.coalesce(userRoot.get("email"), "")), like));
                userParts.add(cb.like(cb.lower(cb.coalesce(userRoot.get("phone"), "")), like));
                userParts.add(cb.like(cb.lower(cb.coalesce(userRoot.get("externalId"), "")), like));
                ownerSub.select(userRoot.get("userId"))
                        .where(cb.equal(userRoot.get("userId"), root.get("ownerUserId")),
                                cb.or(userParts.toArray(new Predicate[0])));

                predicates.add(cb.or(cb.or(textParts.toArray(new Predicate[0])), cb.exists(ownerSub)));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        }, pageable);
    }

}
