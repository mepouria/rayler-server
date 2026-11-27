package com.rayler.domain.news;

import jakarta.persistence.*;
import lombok.*;

/** Many-to-many link between an Intel post and the games (categories) it covers. */
@Entity
@Table(name = "news_post_games",
       uniqueConstraints = @UniqueConstraint(name="uq_news_game", columnNames = {"post_id", "category_id"}),
       indexes = {@Index(name="ix_npg_post", columnList="post_id"), @Index(name="ix_npg_category", columnList="category_id")})
@Getter @Setter @Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED) @AllArgsConstructor
public class NewsPostGame {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "post_id", nullable = false)
    private Long postId;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;
}
