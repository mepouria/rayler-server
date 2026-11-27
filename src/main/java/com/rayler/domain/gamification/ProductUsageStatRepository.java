package com.rayler.domain.gamification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProductUsageStatRepository extends JpaRepository<ProductUsageStat, Long> {

    Optional<ProductUsageStat> findByUserIdAndProductCode(Long userId, String productCode);

    List<ProductUsageStat> findAllByUserId(Long userId);
}
