package com.rayler.domain.community;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ContentStarRepository extends JpaRepository<ContentStar, Long> {
    Optional<ContentStar> findByTargetTypeAndTargetIdAndUserId(String targetType, String targetId, Long userId);
    long countByTargetTypeAndTargetId(String targetType, String targetId);
    boolean existsByTargetTypeAndTargetIdAndUserId(String targetType, String targetId, Long userId);
    void deleteByTargetTypeAndTargetIdAndUserId(String targetType, String targetId, Long userId);
    List<ContentStar> findByUserIdOrderByCreatedAtDesc(Long userId);
}
