package com.rayler.domain.gamification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ArenaRewardRepository extends JpaRepository<ArenaReward, Long> {

    Optional<ArenaReward> findByRuleTypeAndRuleKey(String ruleType, String ruleKey);

    List<ArenaReward> findAllByRuleTypeAndActiveTrue(String ruleType);

    List<ArenaReward> findAllByOrderByRuleTypeAscRuleKeyAsc();

    List<ArenaReward> findAllByActiveTrue();
}
