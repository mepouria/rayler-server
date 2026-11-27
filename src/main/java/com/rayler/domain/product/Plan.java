package com.rayler.domain.product;

import com.rayler.common.base.BaseEntity;
import com.rayler.common.base.ExternalIdListener;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "plans", uniqueConstraints = @UniqueConstraint(columnNames = {"product_id", "plan_key"}))
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EntityListeners(ExternalIdListener.class)
public class Plan extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "plans_seq")
    @SequenceGenerator(name = "plans_seq", sequenceName = "plans_seq", allocationSize = 50)
    private Long id;

    @Column(name = "external_id", unique = true, length = 32)
    private String externalId;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "plan_key", nullable = false, length = 32)
    private String planKey;

    @Column(name = "display_name", nullable = false, length = 128)
    private String displayName;

    @Column(name = "display_name_fa", length = 128)
    private String displayNameFa;

    @Column(name = "display_name_en", length = 128)
    private String displayNameEn;

    /** null = lifetime */
    @Column(name = "duration_seconds")
    private Long durationSeconds;

    @Column(name = "seat_quantity", nullable = false)
    @Builder.Default
    private int seatQuantity = 1;

    @Column(name = "max_hwid", nullable = false)
    @Builder.Default
    private int maxHwid = 1;

    /** Maximum aggregate quantity of this product allowed in one cart; 0 keeps the legacy default. */
    @Column(name = "max_cart_quantity", nullable = false)
    @Builder.Default
    private int maxCartQuantity = 0;

    @Column(name = "price_amount", nullable = false)
    @Builder.Default
    private long priceAmount = 0;

    @Column(nullable = false, length = 8)
    @Builder.Default
    private String currency = "IRR";

    @Column(name = "features_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String featuresJson = "[]";

    @Column(name = "is_public", nullable = false)
    @Builder.Default
    private boolean publicPlan = true;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private boolean active = true;

    @Column(name = "sort_order", nullable = false)
    @Builder.Default
    private int sortOrder = 0;

}
