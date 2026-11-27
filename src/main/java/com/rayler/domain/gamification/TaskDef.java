package com.rayler.domain.gamification;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

/**
 * A task in the Arena. Tasks award XP and/or rank points; they can be one-shot
 * or repeating (daily / weekly / monthly) so users always have something to chase.
 */
@Entity
@Table(name = "arena_tasks", uniqueConstraints = @UniqueConstraint(name = "uk_arena_task_key", columnNames = "task_key"))
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class TaskDef extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "arena_task_seq")
    @SequenceGenerator(name = "arena_task_seq", sequenceName = "arena_task_seq", allocationSize = 20)
    private Long id;

    @Column(name = "task_key", nullable = false, length = 64)
    private String taskKey;

    @Column(nullable = false, length = 140)
    private String title;

    @Column(length = 400)
    private String description;

    /** one_time | daily | weekly | monthly */
    @Column(name = "task_type", nullable = false, length = 16)
    @Builder.Default
    private String taskType = "daily";

    /** Event counter this task listens on (login, thread, reply, comment, purchase, usage_minutes, like_received, referral). */
    @Column(name = "event_key", nullable = false, length = 48)
    private String eventKey;

    /** How many event occurrences complete one period of this task. */
    @Column(name = "target_count", nullable = false)
    @Builder.Default
    private int targetCount = 1;

    @Column(name = "xp_reward", nullable = false)
    @Builder.Default
    private int xpReward = 0;

    @Column(name = "rp_reward", nullable = false)
    @Builder.Default
    private int rpReward = 0;

    @Column(name = "sort_order", nullable = false)
    @Builder.Default
    private int sortOrder = 100;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;
}
