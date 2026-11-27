package com.rayler.domain.gamification;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ArenaRewardClaimRepository extends JpaRepository<ArenaRewardClaim, Long> {

    boolean existsByUserIdAndRewardId(Long userId, Long rewardId);

    Optional<ArenaRewardClaim> findByUserIdAndRewardId(Long userId, Long rewardId);

    List<ArenaRewardClaim> findAllByUserIdOrderByCreatedAtDesc(Long userId);

    Page<ArenaRewardClaim> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
