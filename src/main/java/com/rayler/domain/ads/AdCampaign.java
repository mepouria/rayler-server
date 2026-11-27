package com.rayler.domain.ads;

import com.rayler.common.base.BaseEntity;
import com.rayler.common.base.ExternalIdListener;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * An advertising campaign. Placement decides where it renders:
 *  - topbar        : the slim bar above the navbar (short text + link)
 *  - footer        : the strip inside the site footer
 *  - inline        : decorative ad boxes inside content pages (intel, community, ...)
 *  - video         : pre-roll inside the video player (image/GIF countdown or video w/ skip)
 */
@Entity
@Table(name = "ad_campaigns", indexes = {
        @Index(name = "idx_ads_placement", columnList = "placement, active")
})
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EntityListeners(ExternalIdListener.class)
public class AdCampaign extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "ad_campaign_seq")
    @SequenceGenerator(name = "ad_campaign_seq", sequenceName = "ad_campaign_seq", allocationSize = 20)
    private Long id;

    @Column(name = "external_id", unique = true, length = 36)
    private String externalId;

    /** Admin-facing campaign name. */
    @Column(nullable = false, length = 140)
    private String name;

    /** topbar | footer | inline | video */
    @Column(nullable = false, length = 16)
    private String placement;

    /** Visual variant for inline boxes (1..4) - lets admins pick a design per box. */
    @Column(name = "design_variant", nullable = false)
    @Builder.Default
    private int designVariant = 1;

    /** Short line for text placements (<= 60 chars, single line on mobile). */
    @Column(length = 120)
    private String text;

    /** Image / GIF creative URL (inline boxes + video image ads). */
    @Column(name = "image_url", length = 512)
    private String imageUrl;

    /** Video creative URL for pre-roll ads. */
    @Column(name = "video_url", length = 512)
    private String videoUrl;

    /** Where the user goes on click. */
    @Column(name = "target_url", nullable = false, length = 512)
    private String targetUrl;

    /** Pages this inline ad may appear on (CSV): intel,community,products,home,download,learning. Empty = all. */
    @Column(length = 120)
    private String pages;

    @Column(name = "starts_at")
    private Instant startsAt;

    @Column(name = "ends_at")
    private Instant endsAt;

    /** ISO days of week (1=Mon .. 7=Sun). Empty = every day. Tehran timezone. */
    @Column(name = "days_of_week", length = 16)
    private String daysOfWeek;

    /** Active hour window (Tehran time). Null = all day. */
    @Column(name = "hour_start")
    private Integer hourStart;

    @Column(name = "hour_end")
    private Integer hourEnd;

    /** For image/GIF pre-rolls: how long the ad stays on screen (seconds). */
    @Column(name = "image_duration_seconds")
    @Builder.Default
    private Integer imageDurationSeconds = 6;

    /** For video pre-rolls: after how many seconds the skip button unlocks. */
    @Column(name = "skip_after_seconds")
    @Builder.Default
    private Integer skipAfterSeconds = 5;

    /** Higher priority wins when several campaigns compete for the same slot. */
    @Column(nullable = false)
    @Builder.Default
    private int priority = 0;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

    // ---- aggregated counters (raw impressions/clicks live in child tables) ----

    @Column(name = "views_count", nullable = false)
    @Builder.Default
    private long viewsCount = 0L;

    @Column(name = "clicks_count", nullable = false)
    @Builder.Default
    private long clicksCount = 0L;

    @Column(name = "unique_viewers", nullable = false)
    @Builder.Default
    private long uniqueViewers = 0L;

    @Column(name = "created_by_admin_id")
    private Long createdByAdminId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }
}
