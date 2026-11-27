
package com.rayler.domain.review;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ProductReviewRepository
        extends JpaRepository<ProductReview, Long> {

 Page<ProductReview> findByProductIdAndStatus(
         Long productId,
         String status,
         Pageable pageable
 );

 Page<ProductReview> findByStatus(
         String status,
         Pageable pageable
 );

 Optional<ProductReview> findByProductIdAndUserId(
         Long productId,
         Long userId
 );

 Optional<ProductReview> findByExternalId(String externalId);

 Page<ProductReview> findByUserId(
         Long userId,
         Pageable pageable
 );

 long countByUserId(Long userId);

 long countByProductIdAndStatus(
         Long productId,
         String status
 );

 long countByProductId(Long productId);

 long countByStatus(String status);

 @Query("""
        select avg(r.rating)
        from ProductReview r
        where r.productId = :productId
          and r.status = :status
        """)
 Double averageRating(
         @Param("productId") Long productId,
         @Param("status") String status
 );
}
