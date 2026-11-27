package com.rayler.domain.license;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "trial_claims", uniqueConstraints = @UniqueConstraint(
        name = "uq_trial_product_device_policy",
        columnNames = {"product_id", "device_id", "policy_version"}
))
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class TrialClaim extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "trial_claims_seq")
    @SequenceGenerator(name = "trial_claims_seq", sequenceName = "trial_claims_seq", allocationSize = 50)
    private Long id;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "device_id", nullable = false)
    private Long deviceId;

    @Column(name = "fingerprint_version", nullable = false)
    private int fingerprintVersion;

    @Column(name = "policy_version", nullable = false)
    private int policyVersion;

    @Column(name = "license_id")
    private Long licenseId;

    @Column(name = "account_id")
    private Long accountId;

    @Column(name = "claimed_at", nullable = false)
    private Instant claimedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "decision_reason", length = 64)
    private String decisionReason;
}
