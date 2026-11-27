package com.rayler.domain.ads;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/** A (debounced) ad click. Attribution mirrors AdImpression. */
@Entity
@Table(name = "ad_clicks", indexes = {
        @Index(name = "idx_ad_click_ad", columnList = "ad_id, id"),
        @Index(name = "idx_ad_click_context", columnList = "context_type, context_id")
})
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class AdClick extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "ad_click_seq")
    @SequenceGenerator(name = "ad_click_seq", sequenceName = "ad_click_seq", allocationSize = 50)
    private Long id;

    @Column(name = "ad_id", nullable = false)
    private Long adId;

    @Column(name = "viewer_key", nullable = false, length = 64)
    private String viewerKey;

    @Column(name = "context_type", nullable = false, length = 32)
    @Builder.Default
    private String contextType = "page";

    @Column(name = "context_id", length = 64)
    private String contextId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }
}
