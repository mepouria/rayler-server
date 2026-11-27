package com.rayler.domain.gamification;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SqlTaskGrantRepository extends JpaRepository<SqlTaskGrant, Long> {

    boolean existsByJobIdAndUserId(Long jobId, Long userId);

    long countByJobId(Long jobId);

    Page<SqlTaskGrant> findAllByJobIdOrderByCreatedAtDesc(Long jobId, Pageable pageable);
}
