package com.rayler.domain.product;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ProductStoryPageRepository extends JpaRepository<ProductStoryPage, Long> {
    Optional<ProductStoryPage> findByProductId(Long productId);
}
