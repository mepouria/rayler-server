package com.rayler.domain.payment;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ProductDiscountRepository extends JpaRepository<ProductDiscount, Long> {
    List<ProductDiscount> findAllByOrderByCreatedAtDesc();
    List<ProductDiscount> findAllByActiveTrueOrderByCreatedAtDesc();
}
