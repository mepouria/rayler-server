package com.rayler.domain.wallet;

import com.rayler.common.base.BaseEntity;
import com.rayler.common.base.ExternalIdListener;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/** An in-flight wallet top-up waiting for the payment gateway callback. */
@Entity
@Table(name = "wallet_topups")
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EntityListeners(ExternalIdListener.class)
public class WalletTopup extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "wallet_topup_seq")
    @SequenceGenerator(name = "wallet_topup_seq", sequenceName = "wallet_topup_seq", allocationSize = 50)
    private Long id;

    @Column(name = "external_id", unique = true, length = 36)
    private String externalId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** Positive amount in Rial. */
    @Column(nullable = false)
    private long amount;

    @Column(nullable = false, length = 8)
    @Builder.Default
    private String currency = "IRR";

    /** pending | paid | failed */
    @Column(nullable = false, length = 16)
    @Builder.Default
    private String status = "pending";

    /** zarinpal | mock */
    @Column(nullable = false, length = 16)
    private String provider;

    @Column(name = "provider_authority", length = 64)
    private String providerAuthority;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "paid_at")
    private Instant paidAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }
}
