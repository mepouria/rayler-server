package com.rayler.domain.gamification;

import com.rayler.common.base.BaseEntity;
import com.rayler.common.base.ExternalIdListener;
import jakarta.persistence.*;
import lombok.*;

/**
 * Persistent progression state for the Arena system (XP levels + rank points).
 * XP itself is stored here (unlike the legacy engine that derived it on the fly).
 */
@Entity
@Table(name = "arena_user_progress")
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EntityListeners(ExternalIdListener.class)
public class UserProgress extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "arena_progress_seq")
    @SequenceGenerator(name = "arena_progress_seq", sequenceName = "arena_progress_seq", allocationSize = 50)
    private Long id;

    @Column(name = "external_id", unique = true, length = 36)
    private String externalId;

    @Column(name = "user_id", unique = true)
    private Long userId;

    /** Lifetime experience points (drives the level curve). */
    @Column(name = "xp_total", nullable = false)
    @Builder.Default
    private long xpTotal = 0L;

    /** Lifetime rank points (drives the 7-rank ladder). */
    @Column(name = "rank_points", nullable = false)
    @Builder.Default
    private long rankPoints = 0L;

    /** Highest level ever reached (level-ups are detected against this). */
    @Column(name = "level_reached", nullable = false)
    @Builder.Default
    private int levelReached = 1;

    /** Highest rank index ever reached (1..7). */
    @Column(name = "rank_reached", nullable = false)
    @Builder.Default
    private int rankReached = 1;

    /** Consecutive login days (resets when a day is skipped). */
    @Column(name = "login_streak", nullable = false)
    @Builder.Default
    private int loginStreak = 0;

    /** Last local (Tehran) date the user logged in - drives the streak counter. */
    @Column(name = "last_login_date", length = 10)
    private String lastLoginDate;

    /** Times this account was active between 02:00-05:00 Tehran time (night owl badge). */
    @Column(name = "night_activity_count", nullable = false)
    @Builder.Default
    private int nightActivityCount = 0;

    /** Lifetime Rial amount spent on paid orders (big spender badge). */
    @Column(name = "total_spent_rials", nullable = false)
    @Builder.Default
    private long totalSpentRials = 0L;

    /** Lifetime likes received on any authored content (crowd favourite badge). */
    @Column(name = "likes_received", nullable = false)
    @Builder.Default
    private long likesReceived = 0L;

    @Column(name = "last_xp_at")
    private java.time.Instant lastXpAt;
}
