package com.rayler.domain.media;

import com.rayler.common.base.BaseEntity;
import com.rayler.common.base.ExternalIdListener;
import jakarta.persistence.*;
import lombok.*;

/**
 * A file in the Media & Storage library. Every file has two orthogonal switches:
 *  - mode   : "media" (rendered: image lightbox / video player) or "download" (forced download)
 *  - access : "public" (anyone with the link) or "restricted" (logged-in users only)
 * Publisher uploads additionally wait for admin approval.
 */
@Entity
@Table(name = "media_assets", indexes = {
        @Index(name = "idx_media_assets_kind", columnList = "kind"),
        @Index(name = "idx_media_assets_uploader", columnList = "uploaded_by_user_id")
})
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EntityListeners(ExternalIdListener.class)
public class MediaAsset extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "media_asset_seq")
    @SequenceGenerator(name = "media_asset_seq", sequenceName = "media_asset_seq", allocationSize = 50)
    private Long id;

    @Column(name = "external_id", unique = true, length = 36)
    private String externalId;

    /** Admin-facing title. */
    @Column(nullable = false, length = 160)
    private String title;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    /** Stored file name inside the assets dir (unguessable). */
    @Column(name = "storage_key", unique = true, nullable = false, length = 128)
    private String storageKey;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    /** image | video | audio | file */
    @Column(nullable = false, length = 12)
    private String kind;

    /** media | download */
    @Column(nullable = false, length = 12)
    @Builder.Default
    private String mode = "media";

    /** public | restricted */
    @Column(nullable = false, length = 12)
    @Builder.Default
    private String access = "public";

    /** Publisher uploads start unapproved; admin uploads are approved instantly. */
    @Column(nullable = false)
    @Builder.Default
    private boolean approved = true;

    @Column(name = "uploaded_by_user_id")
    private Long uploadedByUserId;

    /** "admin" or "publisher". */
    @Column(name = "uploaded_by_role", length = 16)
    @Builder.Default
    private String uploadedByRole = "admin";

    @Column(name = "download_count", nullable = false)
    @Builder.Default
    private long downloadCount = 0L;
}
