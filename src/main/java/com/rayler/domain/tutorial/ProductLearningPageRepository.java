package com.rayler.domain.tutorial;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ProductLearningPageRepository extends JpaRepository<ProductLearningPage, Long> {
    Optional<ProductLearningPage> findByProductId(Long productId);
}
