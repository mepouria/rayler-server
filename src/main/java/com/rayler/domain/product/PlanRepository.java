package com.rayler.domain.product;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface PlanRepository extends JpaRepository<Plan, Long> {
    List<Plan> findByProductIdAndPublicPlanTrueAndActiveTrueOrderBySortOrderAscIdAsc(Long productId);
    List<Plan> findByProductIdOrderBySortOrderAscIdAsc(Long productId);
    Optional<Plan> findByProductIdAndPlanKey(Long productId, String planKey);
    Optional<Plan> findByExternalId(String externalId);
}
