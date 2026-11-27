package com.rayler.domain.gamification;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

/**
 * Definition of a secret achievement badge. Users never see how a locked badge is
 * earned - they must discover it themselves (or get it by accident).
 */
@Entity
@Table(name = "arena_badges", uniqueConstraints = @UniqueConstraint(name = "uk_arena_badge_key", columnNames = "badge_key"))
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class BadgeDef extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "arena_badge_seq")
    @SequenceGenerator(name = "arena_badge_seq", sequenceName = "arena_badge_seq", allocationSize = 20)
    private Long id;

    /** Stable identifier (a-z0-9_-) referenced by UserBadge and rewards. */
    @Column(name = "badge_key", nullable = false, length = 48)
    private String badgeKey;

    /** Public title shown once earned (e.g. «شب‌زنده‌دار»). */
    @Column(nullable = false, length = 120)
    private String title;

    /** Short flavour text shown once earned. Never reveals the unlock condition. */
    @Column(length = 300)
    private String description;

    /** Icon key rendered by the frontend (badge icons keep one fixed aspect). */
    @Column(name = "icon_key", nullable = false, length = 48)
    @Builder.Default
    private String iconKey = "medal";

    /** Machine-readable trigger condition (evaluated by the Arena engine). */
    @Column(name = "trigger_key", nullable = false, length = 64)
    private String triggerKey;

    /** Threshold for the trigger (e.g. 25 threads, 100 likes). */
    @Column(name = "trigger_threshold", nullable = false)
    @Builder.Default
    private long triggerThreshold = 1L;

    /** Optional reward granted the moment the badge is earned. */
    @Column(name = "reward_type", length = 32)
    private String rewardType; // none | license | discount_percent | discount_amount

    @Column(name = "reward_product_id")
    private Long rewardProductId;

    @Column(name = "reward_duration_days")
    private Integer rewardDurationDays;

    @Column(name = "reward_percent_off")
    private Integer rewardPercentOff;

    @Column(name = "reward_amount_off")
    private Long rewardAmountOff;

    @Column(name = "sort_order", nullable = false)
    @Builder.Default
    private int sortOrder = 100;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;
}
