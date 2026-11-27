package com.rayler.domain.license;

import com.rayler.common.base.BaseEntity;
import com.rayler.common.base.ExternalIdListener;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "licenses")
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EntityListeners(ExternalIdListener.class)
public class License extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "licenses_seq")
    @SequenceGenerator(name = "licenses_seq", sequenceName = "licenses_seq", allocationSize = 50)
    private Long id;

    @Column(name = "external_id", unique = true, length = 36)
    private String externalId;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "plan_id")
    private Long planId;

    @Column(name = "owner_user_id")
    private Long ownerUserId;

    /**
    * Plain-text license key. Stored un-hashed on purpose so admins can view,
    * copy and search keys, and owners can re-reveal their key from the panel.
    */
    @Column(name = "license_key", unique = true, length = 64)
    private String licenseKey;

    /** Optional legacy hash column (kept for data continuity; new keys store the plain key). */
    @Column(name = "license_key_hash", unique = true, length = 64)
    private String licenseKeyHash;

    @Column(name = "key_prefix", nullable = false, length = 16)
    private String keyPrefix;

    /**
    * Comma-separated history of previous keys of this license (key rotations).
    * Admin-only: searchable and visible from the admin licenses panel.
    */
    @Column(name = "previous_keys", columnDefinition = "TEXT")
    private String previousKeys;

    @Column(nullable = false, length = 16)
    @Builder.Default
    private String status = "active";

    @Column(name = "max_hwid", nullable = false)
    @Builder.Default
    private int maxHwid = 1;

    @Column(name = "seat_limit", nullable = false)
    @Builder.Default
    private int seatLimit = 1;

    @Column(name = "starts_at")
    private Instant startsAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "purchased_seats", nullable = false)
    @Builder.Default
    private int purchasedSeats = 1;

    @Column(name = "features_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String featuresJson = "[]";

    @Column(name = "policy_snapshot_json", columnDefinition = "TEXT")
    private String policySnapshotJson;

    @Column(name = "plan_snapshot_json", columnDefinition = "TEXT")
    private String planSnapshotJson;

    @Column(columnDefinition = "TEXT")
    private String note;

    @Column(nullable = false, length = 32)
    @Builder.Default
    private String source = "manual";

    @Column(name = "created_by", length = 64)
    private String createdBy;

}
