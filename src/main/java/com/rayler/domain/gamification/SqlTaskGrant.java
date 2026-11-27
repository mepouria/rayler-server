package com.rayler.domain.gamification;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

/**
 * One-time reward ledger for SQL task jobs: a (job, user) pair is written the
 * first time the user appears in the job's result set, so re-running the same
 * query never double-pays an account.
 */
@Entity
@Table(name = "sql_task_grants",
        uniqueConstraints = @UniqueConstraint(name = "uq_sql_task_grants_job_user", columnNames = {"job_id", "user_id"}),
        indexes = {
                @Index(name = "idx_sql_task_grants_user", columnList = "user_id")
        })
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class SqlTaskGrant extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sql_task_grants_seq")
    @SequenceGenerator(name = "sql_task_grants_seq", sequenceName = "sql_task_grants_seq", allocationSize = 50)
    private Long id;

    @Column(name = "job_id", nullable = false)
    private Long jobId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "run_id")
    private Long runId;

    @Column(name = "xp_granted", nullable = false)
    @Builder.Default
    private int xpGranted = 0;

    @Column(name = "rp_granted", nullable = false)
    @Builder.Default
    private int rpGranted = 0;
}
