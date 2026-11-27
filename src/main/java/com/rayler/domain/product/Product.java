package com.rayler.domain.product;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "products")
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class Product extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "products_seq")
    @SequenceGenerator(name = "products_seq", sequenceName = "products_seq", allocationSize = 50)
    private Long id;

    @Column(nullable = false, unique = true, length = 64)
    private String code;

    @Column(name = "display_name", nullable = false, length = 128)
    private String displayName;

    @Column(columnDefinition = "TEXT")
    private String description;

    /** Optional HTTPS image hosted by the Rayler website/CDN. */
    @Column(name = "icon_url", length = 512)
    private String iconUrl;

    /** Wide banner image shown on product cards and the product detail hero. */
    @Column(name = "banner_url", length = 512)
    private String bannerUrl;

    @Column(name = "category_id")
    private Long categoryId;

    /**
     * Feature keys a TRIAL license of this product grants (JSON array string).
     * Empty array = full access during trial. Admin-configured per product.
     */
    @Column(name = "trial_features_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String trialFeaturesJson = "[]";

    @Column(nullable = false, length = 16)
    @Builder.Default
    private String status = "active";
}
