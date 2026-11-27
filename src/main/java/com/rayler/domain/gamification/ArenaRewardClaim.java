package com.rayler.domain.gamification;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/** History of rewards granted to a user (one row per user + reward rule). */
@Entity
@Table(name = "arena_reward_claims",
        uniqueConstraints = @UniqueConstraint(name = "uk_arena_reward_claim", columnNames = {"user_id", "reward_id"}))
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class ArenaRewardClaim extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "reward_id", nullable = false)
    private Long rewardId;

    /** license | discount_percent | discount_amount | none */
    @Column(name = "grant_type", nullable = false, length = 32)
    private String grantType;

    /** License external id or discount code - whatever was handed out. */
    @Column(name = "reference", length = 120)
    private String reference;

    @Column(name = "summary", length = 300)
    private String summary;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }
}
