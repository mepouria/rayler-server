package com.rayler.domain.community;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "content_reactions",
       uniqueConstraints = @UniqueConstraint(name = "uq_content_reaction_user_target", columnNames = {"target_type", "target_id", "user_id"}),
       indexes = @Index(name = "ix_content_reaction_target", columnList = "target_type,target_id"))
@Getter @Setter @Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED) @AllArgsConstructor
public class ContentReaction extends BaseEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "target_type", nullable = false, length = 24)
    private String targetType;

    @Column(name = "target_id", nullable = false, length = 100)
    private String targetId;

    @Column(name = "user_id", nullable = false)
    private Long userId;
}
