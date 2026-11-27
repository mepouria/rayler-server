package com.rayler.domain.gamification;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BadSportIncidentRepository extends JpaRepository<BadSportIncident, Long> {

    Page<BadSportIncident> findAllByOrderByCreatedAtDesc(Pageable pageable);

    java.util.List<BadSportIncident> findAllByUserIdOrderByCreatedAtDesc(Long userId);
}
