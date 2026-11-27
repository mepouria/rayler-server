package com.rayler.domain.community;

import jakarta.persistence.*;
import lombok.*;

/** Many-to-many link between a community thread and the games (categories) it discusses. */
@Entity
@Table(name = "community_thread_games",
       uniqueConstraints = @UniqueConstraint(name="uq_thread_game", columnNames = {"thread_id", "category_id"}),
       indexes = {@Index(name="ix_ctg_thread", columnList="thread_id"), @Index(name="ix_ctg_category", columnList="category_id")})
@Getter @Setter @Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED) @AllArgsConstructor
public class CommunityThreadGame {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "thread_id", nullable = false)
    private Long threadId;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;
}
