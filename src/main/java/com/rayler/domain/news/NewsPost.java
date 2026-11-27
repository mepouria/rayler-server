package com.rayler.domain.news;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "news_posts", uniqueConstraints = @UniqueConstraint(name = "uk_news_posts_slug", columnNames = "slug"), indexes = {
        @Index(name = "ix_news_posts_status_published", columnList = "status,published_at")
})
@Getter @Setter @Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class NewsPost extends BaseEntity {
    @Id @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "news_posts_seq")
    @SequenceGenerator(name = "news_posts_seq", sequenceName = "news_posts_seq", allocationSize = 50)
    private Long id;

    @Column(nullable = false, length = 180)
    private String title;

    @Column(nullable = false, unique = true, length = 200)
    private String slug;

    @Column(length = 500)
    private String excerpt;

    @Column(name = "cover_image_url", length = 512)
    private String coverImageUrl;

    /** GrapesJS page content serialized as JSON; rendered by the public Intel page renderer. */
    @Column(name = "blocks_json", columnDefinition = "TEXT")
    private String blocksJson;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;

    /** draft | published | archived */
    @Column(nullable = false, length = 16)
    @Builder.Default private String status = "draft";

    @Column(name = "comments_enabled", nullable = false)
    @Builder.Default private boolean commentsEnabled = true;

    @Column(name = "comments_require_approval", nullable = false)
    @Builder.Default private boolean commentsRequireApproval = true;

    @Column(name = "author_user_id", nullable = false)
    private Long authorUserId;

    /** How many times this post detail page was opened (deduplicated per viewer). */
    @Column(name = "views_count", nullable = false)
    @Builder.Default private long viewsCount = 0;

    @Column(name = "published_at")
    private Instant publishedAt;
}
