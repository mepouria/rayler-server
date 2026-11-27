package com.rayler.domain.community;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

/**
 * GitHub-style star on community content. Unlike likes (ContentReaction),
 * stars are only awarded by trusted members (tier 3+, admins) and highlight
 * genuinely valuable threads.
 */
@Entity
@Table(name = "content_stars",
       uniqueConstraints = @UniqueConstraint(name="uq_content_star_user_target", columnNames = {"target_type", "target_id", "user_id"}),
       indexes = @Index(name="ix_content_star_target", columnList="target_type,target_id"))
@Getter @Setter @Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED) @AllArgsConstructor
public class ContentStar extends BaseEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "target_type", nullable = false, length = 24)
    private String targetType;

    @Column(name = "target_id", nullable = false, length = 100)
    private String targetId;

    @Column(name = "user_id", nullable = false)
    private Long userId;
}
