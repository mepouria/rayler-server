package com.rayler.domain.tutorial;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Rich learning page attached to a product (the redesigned tutorial system).
 * Built with the same block editor as Intel posts, published independently
 * from the product itself, and only visible to customers holding an active
 * license for the product.
 */
@Entity
@Table(name = "product_learning_pages",
       uniqueConstraints = @UniqueConstraint(name = "uq_learning_page_product", columnNames = "product_id"))
@Getter @Setter @Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class ProductLearningPage extends BaseEntity {
    @Id @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "learning_pages_seq")
    @SequenceGenerator(name = "learning_pages_seq", sequenceName = "learning_pages_seq", allocationSize = 50)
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
