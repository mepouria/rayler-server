package com.rayler.domain.gamification;

import com.rayler.common.base.BaseEntity;
import com.rayler.common.base.ExternalIdListener;
import jakarta.persistence.*;
import lombok.*;

/**
 * Admin-managed milestone reward: "reach level/rank/badge X, get Y".
 * Y can be a fully configured license, a discount code, or nothing (cosmetic).
 */
@Entity
@Table(name = "arena_rewards",
        uniqueConstraints = @UniqueConstraint(name = "uk_arena_reward_rule", columnNames = {"rule_type", "rule_key"}))
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EntityListeners(ExternalIdListener.class)
public class ArenaReward extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "arena_reward_seq")
    @SequenceGenerator(name = "arena_reward_seq", sequenceName = "arena_reward_seq", allocationSize = 20)
    private Long id;

    @Column(name = "external_id", unique = true, length = 36)
    private String externalId;

    /** level | rank | badge */
    @Column(name = "rule_type", nullable = false, length = 16)
    private String ruleType;

    /** Level number, rank index (2..7) or badge key. */
    @Column(name = "rule_key", nullable = false, length = 64)
    private String ruleKey;

    /** Displayed title, e.g. «جایزه لول ۱۰۰». */
    @Column(nullable = false, length = 140)
    private String title;

    /** none | license | discount_percent | discount_amount */
    @Column(name = "grant_type", nullable = false, length = 32)
    @Builder.Default
    private String grantType = "none";

    // ---- License grant configuration (used when grantType = license) ----

    @Column(name = "product_id")
    private Long productId;

    @Column(name = "duration_days")
    private Integer durationDays;

    @Column(name = "seat_quantity")
    private Integer seatQuantity;

    @Column(name = "features_json", columnDefinition = "TEXT")
    private String featuresJson;

    // ---- Discount grant configuration ----

    @Column(name = "percent_off")
    private Integer percentOff;

    @Column(name = "amount_off")
    private Long amountOff;

    /** Validity window of the generated discount code (days). */
    @Column(name = "code_valid_days")
    @Builder.Default
    private Integer codeValidDays = 30;

    @Column(name = "created_by_admin_id")
    private Long createdByAdminId;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;
}
