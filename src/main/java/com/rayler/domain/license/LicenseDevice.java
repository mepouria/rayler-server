package com.rayler.domain.license;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "license_devices", uniqueConstraints = @UniqueConstraint(columnNames = {"license_id", "hwid"}))
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class LicenseDevice extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "license_devices_seq")
    @SequenceGenerator(name = "license_devices_seq", sequenceName = "license_devices_seq", allocationSize = 50)
    private Long id;

    @Column(name = "license_id", nullable = false)
    private Long licenseId;

    @Column(nullable = false, length = 128)
    private String hwid;

    @Column(name = "device_name", length = 128)
    private String deviceName;

    @Column(nullable = false, length = 16)
    @Builder.Default
    private String status = "active";

    @Column(name = "last_seen_at")
    private Instant lastSeenAt;

    @Column(name = "bound_at", nullable = false)
    private Instant boundAt;
}
