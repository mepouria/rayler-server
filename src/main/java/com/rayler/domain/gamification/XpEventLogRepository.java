package com.rayler.domain.gamification;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface XpEventLogRepository extends JpaRepository<XpEventLog, Long> {

    boolean existsByUserIdAndSourceKey(Long userId, String sourceKey);

    Optional<XpEventLog> findTopByUserIdOrderByIdDesc(Long userId);

    List<XpEventLog> findAllByUserIdAndIdGreaterThanOrderByIdAsc(Long userId, Long afterId, Pageable pageable);

    long countByUserIdAndSource(Long userId, String source);
}
