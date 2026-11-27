package com.rayler.domain.ads;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * A single (deduplicated) ad view. contextType/contextId attribute the view to
 * the page or the Intel post it appeared in - the basis for publisher payouts.
 */
@Entity
@Table(name = "ad_impressions", indexes = {
        @Index(name = "idx_ad_imp_ad", columnList = "ad_id, id"),
        @Index(name = "idx_ad_imp_context", columnList = "context_type, context_id"),
        @Index(name = "idx_ad_imp_created", columnList = "created_at")
})
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class AdImpression extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "ad_imp_seq")
    @SequenceGenerator(name = "ad_imp_seq", sequenceName = "ad_imp_seq", allocationSize = 50)
    private Long id;

    @Column(name = "ad_id", nullable = false)
    private Long adId;

    /** u:<userId> or g:<guest viewer cookie>. */
    @Column(name = "viewer_key", nullable = false, length = 64)
    private String viewerKey;

    /** page | intel_post | community_thread | product ... */
    @Column(name = "context_type", nullable = false, length = 32)
    @Builder.Default
    private String contextType = "page";

    /** External id of the context (e.g. intel post slug/external id). */
    @Column(name = "context_id", length = 64)
    private String contextId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }
}
