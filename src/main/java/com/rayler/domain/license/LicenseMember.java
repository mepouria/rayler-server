package com.rayler.domain.license;

import com.rayler.common.base.BaseEntity;
import com.rayler.common.base.ExternalIdListener;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(
        name = "license_members",
        uniqueConstraints = @UniqueConstraint(columnNames = {"license_id", "user_id"})
)
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EntityListeners(ExternalIdListener.class)
public class LicenseMember extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "license_members_seq")
    @SequenceGenerator(name = "license_members_seq", sequenceName = "license_members_seq", allocationSize = 50)
    private Long id;

    @Column(name = "external_id", unique = true, length = 32)
    private String externalId;

    @Column(name = "license_id", nullable = false)
    private Long licenseId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** owner | member */
    @Column(nullable = false, length = 16)
    @Builder.Default
    private String role = "member";

    @Column(nullable = false, length = 16)
    @Builder.Default
    private String status = "active";

    @Column(name = "invited_by_user_id")
    private Long invitedByUserId;

    @Column(name = "invited_at")
    private java.time.Instant invitedAt;

    @Column(name = "accepted_at")
    private java.time.Instant acceptedAt;

}