package com.rayler.domain.product;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Public marketing/story page attached to a product - the Intel-style space an
 * admin writes independently to pitch the product (text, images, sample
 * videos). Unlike the learning page it is visible to everyone, no license
 * required, and renders on the product detail page between plans and reviews.
 */
@Entity
@Table(name = "product_story_pages",
       uniqueConstraints = @UniqueConstraint(name = "uq_story_page_product", columnNames = "product_id"))
@Getter @Setter @Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class ProductStoryPage extends BaseEntity {
    @Id @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "story_pages_seq")
    @SequenceGenerator(name = "story_pages_seq", sequenceName = "story_pages_seq", allocationSize = 50)
    private Long id;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    /** TipTap/Intel-style blocks serialized as JSON. */
    @Column(name = "blocks_json", columnDefinition = "TEXT")
    private String blocksJson;

    /** draft | published */
    @Column(nullable = false, length = 16)
    @Builder.Default private String status = "draft";

    @Column(name = "updated_by", nullable = false)
    private Long updatedBy;

    @Column(name = "published_at")
    private Instant publishedAt;
}
