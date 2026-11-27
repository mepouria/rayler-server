package com.rayler.domain.gamification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SqlTaskJobRepository extends JpaRepository<SqlTaskJob, Long> {

    Optional<SqlTaskJob> findByExternalId(String externalId);

    List<SqlTaskJob> findAllByEnabledTrue();

    List<SqlTaskJob> findAllByOrderByCreatedAtDescIdDesc();
}
