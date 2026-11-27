package com.rayler.domain.community;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface ContentReactionRepository extends JpaRepository<ContentReaction, Long> {
    long countByTargetTypeAndTargetId(String targetType, String targetId);
    Optional<ContentReaction> findByTargetTypeAndTargetIdAndUserId(String targetType, String targetId, Long userId);
}
