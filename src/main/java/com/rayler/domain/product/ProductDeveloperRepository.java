package com.rayler.domain.product;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

public interface ProductDeveloperRepository extends JpaRepository<ProductDeveloper, Long> {
    List<ProductDeveloper> findByProductIdOrderBySortOrderAscIdAsc(Long productId);

    @Transactional
    void deleteByProductId(Long productId);
}
