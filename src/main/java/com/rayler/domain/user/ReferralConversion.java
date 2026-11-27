package com.rayler.domain.user;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

/** A referral is qualified only after the invited account completes its first paid order. */
@Entity
@Table(name = "referral_conversions", uniqueConstraints = {
        @UniqueConstraint(name = "uq_referral_referred_user", columnNames = "referred_user_id")
}, indexes = {
        @Index(name = "ix_referral_referrer_created", columnList = "referrer_user_id,created_at")
})
@Getter @Setter @Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED) @AllArgsConstructor
public class ReferralConversion extends BaseEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "referrer_user_id", nullable = false)
    private Long referrerUserId;

    @Column(name = "referred_user_id", nullable = false)
    private Long referredUserId;

    @Column(name = "first_paid_order_id", nullable = false)
    private Long firstPaidOrderId;

    @Column(name = "reward_code", length = 32)
    private String rewardCode;

    @Column(name = "discount_amount", nullable = false)
    @Builder.Default private long discountAmount = 0;

    @Column(name = "xp_granted", nullable = false)
    @Builder.Default private long xpGranted = 0;
}
