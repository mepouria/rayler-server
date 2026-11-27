package com.rayler.domain.gamification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TaskDefRepository extends JpaRepository<TaskDef, Long> {

    Optional<TaskDef> findByTaskKey(String taskKey);

    List<TaskDef> findAllByActiveTrueOrderBySortOrderAscIdAsc();

    List<TaskDef> findAllByOrderBySortOrderAscIdAsc();
}
