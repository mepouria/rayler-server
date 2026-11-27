package com.rayler.domain.gamification;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/** A badge a user has earned. Earned badges can be equipped (max 2 showcased). */
@Entity
@Table(name = "arena_user_badges",
        uniqueConstraints = @UniqueConstraint(name = "uk_arena_user_badge", columnNames = {"user_id", "badge_key"}),
        indexes = @Index(name = "idx_arena_user_badges_user", columnList = "user_id"))
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class UserBadge extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "badge_key", nullable = false, length = 48)
    private String badgeKey;

    @Column(name = "earned_at", nullable = false)
    private Instant earnedAt;
}
