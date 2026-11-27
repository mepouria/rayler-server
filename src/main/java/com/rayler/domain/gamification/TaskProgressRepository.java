package com.rayler.domain.gamification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TaskProgressRepository extends JpaRepository<TaskProgress, Long> {

    Optional<TaskProgress> findByUserIdAndTaskKeyAndPeriodKey(Long userId, String taskKey, String periodKey);

    List<TaskProgress> findAllByUserId(Long userId);
}
