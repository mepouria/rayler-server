package com.rayler.domain.license;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "activations", indexes = {
        @Index(name = "ix_activation_license_status", columnList = "license_id,status"),
        @Index(name = "ix_activation_license_member_status", columnList = "license_id,member_user_id,status")
})
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class LicenseActivation extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "activations_seq")
    @SequenceGenerator(name = "activations_seq", sequenceName = "activations_seq", allocationSize = 50)
    private Long id;

    @Column(name = "external_id", unique = true, length = 36)
    private String externalId;

    @Column(name = "license_id", nullable = false)
    private Long licenseId;

    @Column(name = "device_id", nullable = false)
    private Long deviceId;

    @Column(name = "member_user_id")
    private Long memberUserId;

    @Column(nullable = false, length = 16)
    @Builder.Default
    private String status = "active";

    @Column(name = "activated_at", nullable = false)
    private Instant activatedAt;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    @Column(name = "released_at")
    private Instant releasedAt;

    @Column(name = "machine_name", length = 128)
    private String machineName;

    @Column(name = "os_version", length = 64)
    private String osVersion;

    @Column(name = "client_version", length = 32)
    private String clientVersion;

    @PrePersist @PreUpdate
    void initializeBeforeInsert() {
        Instant now = Instant.now();
        if (activatedAt == null) activatedAt = now;
        if (lastSeenAt == null) lastSeenAt = now;
        if (externalId == null || externalId.isBlank()) {
            externalId = java.util.UUID.randomUUID().toString().replace("-", "");
        }
    }
}
