package com.rayler.domain.gamification;

import com.rayler.common.base.BaseEntity;
import com.rayler.common.base.ExternalIdListener;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * An owner-defined SQL job (Arena task). The owner writes a SELECT whose
 * RESULT MUST CONTAIN A "user_id" COLUMN - that is the contract between the
 * owner and the engine. The scheduler runs the query on an interval; every
 * account found in the result set receives the configured XP/RP reward
 * exactly once (ledger: sql_task_grants + the XP event dedup).
 */
@Entity
@Table(name = "sql_task_jobs", indexes = {
        @Index(name = "idx_sql_task_jobs_enabled", columnList = "enabled")
})
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EntityListeners(ExternalIdListener.class)
public class SqlTaskJob extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sql_task_jobs_seq")
    @SequenceGenerator(name = "sql_task_jobs_seq", sequenceName = "sql_task_jobs_seq", allocationSize = 20)
    private Long id;

    @Column(name = "external_id", unique = true, length = 36)
    private String externalId;

    @Column(nullable = false, length = 140)
    private String title;

    /** The SELECT statement. Contract: the result must expose a user_id column. */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String queryText;

    @Column(name = "xp_reward", nullable = false)
    @Builder.Default
    private int xpReward = 0;

    @Column(name = "rp_reward", nullable = false)
    @Builder.Default
    private int rpReward = 0;

    /** Minutes between runs (minimum 5). */
    @Column(name = "interval_minutes", nullable = false)
    @Builder.Default
    private int intervalMinutes = 60;

    @Column(nullable = false)
    @Builder.Default
    private boolean enabled = false;

    @Column(name = "last_run_at")
    private Instant lastRunAt;

    /** ok | error | skipped */
    @Column(name = "last_status", length = 16)
    private String lastStatus;

    @Column(name = "last_message", length = 500)
    private String lastMessage;

    @Column(name = "last_rows", nullable = false)
    @Builder.Default
    private long lastRows = 0;

    @Column(name = "last_granted", nullable = false)
    @Builder.Default
    private long lastGranted = 0;

    @Column(name = "created_by_admin_id")
    private Long createdByAdminId;

    @Column(name = "run_count", nullable = false)
    @Builder.Default
    private long runCount = 0;
}
