package com.rayler.domain.gamification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface UserBadgeRepository extends JpaRepository<UserBadge, Long> {

    List<UserBadge> findAllByUserId(Long userId);

    List<UserBadge> findAllByUserIdAndBadgeKeyIn(Long userId, Collection<String> keys);

    boolean existsByUserIdAndBadgeKey(Long userId, String badgeKey);

    void deleteByUserIdAndBadgeKey(Long userId, String badgeKey);
}
