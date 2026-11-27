package com.rayler.domain.tutorial;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProductTutorialVideoRepository extends JpaRepository<ProductTutorialVideo, Long> {
    List<ProductTutorialVideo> findByProductIdAndStatusOrderBySortOrderAscCreatedAtAsc(Long productId, String status);
    List<ProductTutorialVideo> findByProductIdOrderBySortOrderAscCreatedAtAsc(Long productId);
    Optional<ProductTutorialVideo> findByExternalIdAndProductId(String externalId, Long productId);
    Optional<ProductTutorialVideo> findByExternalId(String externalId);
    List<ProductTutorialVideo> findAllByOrderByCreatedAtDesc();
}
