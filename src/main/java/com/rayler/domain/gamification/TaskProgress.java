package com.rayler.domain.gamification;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Per-user progress on a task. For repeating tasks the progress is scoped to a
 * period key ("" for one-time, "2026-W11" / "2026-03-08" style for loops).
 */
@Entity
@Table(name = "arena_task_progress",
        uniqueConstraints = @UniqueConstraint(name = "uk_arena_task_progress",
                columnNames = {"user_id", "task_key", "period_key"}),
        indexes = @Index(name = "idx_arena_task_progress_user", columnList = "user_id"))
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class TaskProgress extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "task_key", nullable = false, length = 64)
    private String taskKey;

    /** Empty for one-time tasks; otherwise the day/week/month bucket this progress belongs to. */
    @Column(name = "period_key", nullable = false, length = 16)
    @Builder.Default
    private String periodKey = "";

    @Column(nullable = false)
    @Builder.Default
    private int progress = 0;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "granted_at")
    private Instant grantedAt;
}
