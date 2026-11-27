package com.rayler.domain.gamification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BadgeDefRepository extends JpaRepository<BadgeDef, Long> {

    Optional<BadgeDef> findByBadgeKey(String badgeKey);

    List<BadgeDef> findAllByActiveTrueOrderBySortOrderAscIdAsc();

    List<BadgeDef> findAllByOrderBySortOrderAscIdAsc();
}
