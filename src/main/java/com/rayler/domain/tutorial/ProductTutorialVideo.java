package com.rayler.domain.tutorial;

import com.rayler.common.base.BaseEntity;
import com.rayler.common.base.ExternalIdListener;
import jakarta.persistence.*;
import lombok.*;

@Entity
@EntityListeners(ExternalIdListener.class)
@Table(name = "product_tutorial_videos", indexes = {
        @Index(name = "idx_tutorial_product_status_sort", columnList = "product_id,status,sort_order")
})
@Getter @Setter @Builder @NoArgsConstructor(access = AccessLevel.PROTECTED) @AllArgsConstructor
public class ProductTutorialVideo extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "product_tutorial_videos_seq")
    @SequenceGenerator(name = "product_tutorial_videos_seq", sequenceName = "product_tutorial_videos_seq", allocationSize = 50)
    private Long id;

    @Column(name = "external_id", unique = true, nullable = false, length = 32)
    private String externalId;
    @Column(name = "product_id", nullable = false)
    private Long productId;
    @Column(name = "title_fa", nullable = false, length = 180)
    private String titleFa;
    @Column(name = "title_en", nullable = false, length = 180)
    private String titleEn;
    @Column(name = "caption_fa", columnDefinition = "TEXT")
    private String captionFa;
    @Column(name = "caption_en", columnDefinition = "TEXT")
    private String captionEn;
    @Column(name = "video_url", nullable = false, length = 1024)
    private String videoUrl;
    @Column(name = "thumbnail_url", length = 1024)
    private String thumbnailUrl;
    @Column(name = "duration_label", length = 32)
    private String durationLabel;
    @Column(name = "sort_order", nullable = false)
    @Builder.Default
    private int sortOrder = 0;
    @Column(nullable = false, length = 16)
    @Builder.Default
    private String status = "published";
    @Column(name = "created_by", length = 64)
    private String createdBy;
}
