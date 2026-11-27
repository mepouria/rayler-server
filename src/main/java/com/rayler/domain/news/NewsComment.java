package com.rayler.domain.news;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "news_comments", indexes = {
        @Index(name = "ix_news_comments_post_status", columnList = "post_id,status,created_at"),
        @Index(name = "ix_news_comments_user", columnList = "user_id")
})
@Getter @Setter @Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class NewsComment extends BaseEntity {
    @Id @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "news_comments_seq")
    @SequenceGenerator(name = "news_comments_seq", sequenceName = "news_comments_seq", allocationSize = 50)
    private Long id;

    @Column(name = "post_id", nullable = false)
    private Long postId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 3000)
    private String body;

    /** pending | approved | rejected */
    @Column(nullable = false, length = 16)
    @Builder.Default private String status = "pending";

    @Column(name = "moderated_by")
    private Long moderatedBy;
}
