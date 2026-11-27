package com.rayler.domain.license;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "device_fingerprints", uniqueConstraints =
        @UniqueConstraint(name = "uq_device_fingerprint_hash", columnNames = "fingerprint_hash"))
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class DeviceFingerprint extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "device_fingerprints_seq")
    @SequenceGenerator(name = "device_fingerprints_seq", sequenceName = "device_fingerprints_seq", allocationSize = 50)
    private Long id;

    @Column(name = "external_id", unique = true, length = 36)
    private String externalId;

    @Column(name = "fingerprint_hash", nullable = false, unique = true, length = 64)
    private String fingerprintHash;

    @Column(name = "fingerprint_version", nullable = false)
    @Builder.Default
    private int fingerprintVersion = 1;

    @Column(name = "first_seen_at", nullable = false)
    private Instant firstSeenAt;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    @Column(name = "risk_score", nullable = false)
    @Builder.Default
    private int riskScore = 0;

    @PrePersist @PreUpdate
    void initializeBeforeInsert() {
        Instant now = Instant.now();
        if (firstSeenAt == null) firstSeenAt = now;
        if (lastSeenAt == null) lastSeenAt = now;
        if (externalId == null || externalId.isBlank()) {
            externalId = java.util.UUID.randomUUID().toString().replace("-", "");
        }
    }
}
