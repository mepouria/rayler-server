package com.rayler.domain.product;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {
    Optional<Product> findByCode(String code);
    boolean existsByCode(String code);
    List<Product> findByStatusOrderByDisplayNameAsc(String status);
    long countByStatus(String status);
    boolean existsByCategoryId(Long categoryId);
    long countByCategoryId(Long categoryId);
    java.util.List<Product> findByCategoryId(Long categoryId);

    // ------------------------------------------------------------------
    // Branch-selected search helpers. Never use "(:param is null or ...)" in
    // JPQL: PostgreSQL may bind the untyped null as bytea and crash with
    // lower(bytea) at runtime. Each method below only binds parameters it
    // actually uses, and the default dispatcher picks the right one.
    // ------------------------------------------------------------------

    @Query("""
        select p from Product p
        where lower(p.status) = lower(:status)
          and p.categoryId = :categoryId
          and (lower(p.displayName) like concat('%', lower(:q), '%')
               or lower(p.code) like concat('%', lower(:q), '%')
               or lower(coalesce(p.description, '')) like concat('%', lower(:q), '%'))
        """)
    Page<Product> searchStatusCategoryText(@Param("q") String q, @Param("status") String status,
                                           @Param("categoryId") Long categoryId, Pageable pageable);

    @Query("""
        select p from Product p
        where lower(p.status) = lower(:status)
          and (lower(p.displayName) like concat('%', lower(:q), '%')
               or lower(p.code) like concat('%', lower(:q), '%')
               or lower(coalesce(p.description, '')) like concat('%', lower(:q), '%'))
        """)
    Page<Product> searchStatusText(@Param("q") String q, @Param("status") String status, Pageable pageable);

    /** Search inside a single status. Category filter handled via Specification when needed. */
    default Page<Product> searchProducts(String q, String status, Long categoryId, Pageable pageable) {
        String query = q == null ? "" : q.trim();
        String st = status == null || status.isBlank() ? "active" : status.trim();
        boolean hasQ = !query.isEmpty();
        if (categoryId != null && hasQ) return searchStatusCategoryText(query, st, categoryId, pageable);
        if (hasQ) return searchStatusText(query, st, pageable);
        // Category-only or no filter: use a Specification so no null is ever bound.
        return findAll((root, cq, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            predicates.add(cb.equal(cb.lower(root.get("status")), st.toLowerCase()));
            if (categoryId != null) predicates.add(cb.equal(root.get("categoryId"), categoryId));
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        }, pageable);
    }

    /** Search across several statuses (e.g. active + deleted for the admin archive view). */
    default Page<Product> searchProductsInStatuses(String q, List<String> statuses, Long categoryId, Pageable pageable) {
        String query = q == null ? "" : q.trim();
        return findAll((root, cq, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            predicates.add(root.get("status").in(statuses));
            if (categoryId != null) predicates.add(cb.equal(root.get("categoryId"), categoryId));
            if (!query.isEmpty()) {
                String like = "%" + query.toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("displayName")), like),
                        cb.like(cb.lower(root.get("code")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("description"), "")), like)));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        }, pageable);
    }

}
