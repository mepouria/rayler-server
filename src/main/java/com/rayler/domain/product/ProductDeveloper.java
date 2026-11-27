package com.rayler.domain.product;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * A person credited as a developer of a product. Two flavours:
 *  - linked to a real Rayler account (userId + username set) → the storefront
 *    renders a clickable profile link;
 *  - a free-text name without an account (userId null) → rendered as a plain,
 *    non-clickable credit.
 */
@Entity
@Table(name = "product_developers",
       indexes = @Index(name = "ix_product_developer_product", columnList = "product_id"))
@Getter @Setter @Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class ProductDeveloper extends BaseEntity {
    @Id @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "product_developers_seq")
    @SequenceGenerator(name = "product_developers_seq", sequenceName = "product_developers_seq", allocationSize = 50)
    private Long id;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    /** Owning user id when the credit links to a real account, otherwise null. */
    @Column(name = "user_id")
    private Long userId;

    /** Denormalized username of the linked account (null for free-text credits). */
    @Column(length = 64)
    private String username;

    /** Display label — the free-text name, or the account's chosen display name. */
    @Column(nullable = false, length = 96)
    private String name;

    @Column(name = "sort_order", nullable = false)
    @Builder.Default private int sortOrder = 0;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
