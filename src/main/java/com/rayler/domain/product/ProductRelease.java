package com.rayler.domain.product;

import com.rayler.common.base.BaseEntity;
import com.rayler.common.base.ExternalIdListener;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(
        name = "product_releases",
        uniqueConstraints = @UniqueConstraint(name = "uq_release_product_version_channel", columnNames = {"product_id", "release_version", "channel"})
)
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EntityListeners(ExternalIdListener.class)
public class ProductRelease extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "product_releases_seq")
    @SequenceGenerator(name = "product_releases_seq", sequenceName = "product_releases_seq", allocationSize = 50)
    private Long id;

    @Column(name = "external_id", unique = true, length = 32)
    private String externalId;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "release_version", nullable = false, length = 32)
    private String releaseVersion;

    /** draft | published */
    @Column(nullable = false, length = 16)
    @Builder.Default
    private String status = "draft";

    @Column(name = "package_path", nullable = false, length = 512)
    private String packagePath;

    @Column(name = "package_sha256", nullable = false, length = 64)
    private String packageSha256;

    @Column(name = "package_size", nullable = false)
    private long packageSize;

    @Column(name = "manifest_json", columnDefinition = "TEXT")
    private String manifestJson;

    @Column(name = "manifest_signature", columnDefinition = "TEXT")
    private String manifestSignature;

    @Column(name = "min_launcher_version", length = 32)
    private String minLauncherVersion;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "channel", length = 32)
    @Builder.Default
    private String channel = "stable";


}