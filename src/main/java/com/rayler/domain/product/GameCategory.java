package com.rayler.domain.product;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "game_categories", uniqueConstraints = @UniqueConstraint(name = "uq_game_categories_slug", columnNames = "slug"))
@Getter @Setter @Builder @NoArgsConstructor(access = AccessLevel.PROTECTED) @AllArgsConstructor
public class GameCategory extends BaseEntity {
    @Id @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "game_categories_seq")
    @SequenceGenerator(name = "game_categories_seq", sequenceName = "game_categories_seq", allocationSize = 50)
    private Long id;
    @Column(name = "external_id", unique = true, length = 32) private String externalId;
    @Column(nullable = false, unique = true, length = 64) private String slug;
    @Column(name = "name_fa", nullable = false, length = 100) private String nameFa;
    @Column(name = "name_en", nullable = false, length = 100) private String nameEn;
    @Column(name = "description_fa", length = 500) private String descriptionFa;
    @Column(name = "description_en", length = 500) private String descriptionEn;
    @Column(name = "icon_url", length = 512) private String iconUrl;
    @Column(name = "accent_color", length = 24) @Builder.Default private String accentColor = "#7385A6";
    @Column(name = "is_active", nullable = false) @Builder.Default private boolean active = true;
    @Column(name = "sort_order", nullable = false) @Builder.Default private int sortOrder = 0;
    @PrePersist @PreUpdate void ensureExternalId() { if (externalId == null || externalId.isBlank()) externalId = java.util.UUID.randomUUID().toString().replace("-", ""); }
}
