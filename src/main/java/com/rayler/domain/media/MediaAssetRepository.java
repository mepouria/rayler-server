package com.rayler.domain.media;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface MediaAssetRepository extends JpaRepository<MediaAsset, Long> {

    Optional<MediaAsset> findByExternalId(String externalId);

    Optional<MediaAsset> findByStorageKey(String storageKey);

    // ------------------------------------------------------------------
    // Branch-selected admin search (same pattern as UserRepository).
    // Never use "(:param is null or ...)" in JPQL: Hibernate 7 can bind an
    // untyped null (or untyped concat argument) as VARBINARY, and PostgreSQL
    // then coerces the '%' literals to bytea and crashes with
    // "function lower(bytea) does not exist" at runtime. Each concrete query
    // below only binds the parameters it actually uses, and every text
    // parameter goes through lower(:q) so it stays firmly typed as varchar.
    // The default dispatcher picks the right query and never binds a null.
    // ------------------------------------------------------------------

    @Query("""
            select a from MediaAsset a
            where lower(a.title) like concat('%', lower(:q), '%')
               or lower(a.originalFilename) like concat('%', lower(:q), '%')
            order by a.createdAt desc, a.id desc
            """)
    Page<MediaAsset> searchByText(@Param("q") String q, Pageable pageable);

    @Query("select a from MediaAsset a where a.kind = :kind order by a.createdAt desc, a.id desc")
    Page<MediaAsset> searchByKind(@Param("kind") String kind, Pageable pageable);

    @Query("""
            select a from MediaAsset a
            where a.kind = :kind
              and (lower(a.title) like concat('%', lower(:q), '%')
                or lower(a.originalFilename) like concat('%', lower(:q), '%'))
            order by a.createdAt desc, a.id desc
            """)
    Page<MediaAsset> searchByKindAndText(@Param("q") String q, @Param("kind") String kind, Pageable pageable);

    /** Dispatching wrapper: selects a concrete query so no null parameters are ever bound. */
    default Page<MediaAsset> search(String q, String kind, Pageable pageable) {
        String query = q == null ? "" : q.trim();
        String kindFilter = kind == null ? "" : kind.trim();
        Pageable stable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        if (!query.isEmpty() && !kindFilter.isEmpty()) return searchByKindAndText(query, kindFilter, pageable);
        if (!query.isEmpty()) return searchByText(query, pageable);
        if (!kindFilter.isEmpty()) return searchByKind(kindFilter, pageable);
        return findAll(stable);
    }

    Page<MediaAsset> findByUploadedByUserIdOrderByCreatedAtDescIdDesc(Long uploadedByUserId, Pageable pageable);
}
